package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchRosterEntryDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamWithMembersInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MatchAdministrationServiceImpl implements MatchAdministrationService {

    private static final String GUEST_FULL_NAME = "Guest";

    private final MatchPermissionsService permissions;
    private final MatchMutations mutations;
    private final MatchRepository matches;
    private final MatchBallotRepository ballots;
    private final MatchBallotCloseRepository closes;
    private final MatchBallotSettings settings;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final TransactionRunner tx;

    @Override
    public MatchInfo confirm(UUID teamId, UUID matchId, List<UUID> additionalMembers,
            Integer guests) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        List<UUID> additions = additionalMembers == null ? List.of() : additionalMembers;
        int guestCount = guests == null ? 0 : guests;
        if (guestCount < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            MatchMutations.requireBeforeKickOff(match, now);
            requireMutable(match);
            if (MatchStatus.CONFIRMED.name().equals(match.status())) {
                // A confirmed match's ballot is CLOSED and stays so — the
                // columns are never re-stamped.
                throw new BusinessException(ErrorCode.MATCH_ALREADY_CONFIRMED);
            }
            return BallotState.CLOSED.name().equals(match.ballotState())
                    ? confirmAfterClose(match, admin, now, additions, guestCount)
                    : confirmBeforeClose(match, admin, now, additions, guestCount);
        });
    }

    /// Pre-close: SOFT_LOCKED required — the early close captures + publishes.
    private MatchInfo confirmBeforeClose(MatchDataValue match, UUID admin, Instant now,
            List<UUID> additionalMembers, Integer guests) {
        if (!now.isBefore(match.votingClosesAt())) {
            // A closed ballot past the close time is the fill-in path's.
            return confirmAfterClose(match, admin, now, additionalMembers, guests);
        }
        if (!additionalMembers.isEmpty() || guests > 0) {
            // The fill-in flow exists only after the close time (owner rule).
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        if (!BallotState.SOFT_LOCKED.name().equals(match.ballotState())) {
            throw new BusinessException(ErrorCode.MATCH_CONFIRM_REQUIRES_SOFT_LOCK);
        }
        int votes = mutations.optIns(match.id());
        int confirmedSize = settings.largestMet(votes)
                .orElseThrow(() -> new BusinessException(ErrorCode.MATCH_CONFIRM_REQUIRES_SOFT_LOCK));
        var aggregate = Match.from(match);
        aggregate.confirmManual(confirmedSize, now);
        aggregate.closeBallot();
        matches.save(aggregate.toData());
        closes.capture(match.id(), now, rosterEntries(match.id(), confirmedSize));
        events.publish(new MatchBallotClosed(match.teamId(), match.id(), now));
        return mutations.view(aggregate.toData(), admin, now);
    }

    /// Post-close fill-in: extend the captured roster to exactly one preset.
    /// The fill-in roster is captured as a NEW close (new closedAt — the
    /// record is replaced) and the close event re-published, so the proposal
    /// regenerates from the fill-in roster through the same eligibility
    /// machinery as any close.
    private MatchInfo confirmAfterClose(MatchDataValue match, UUID admin, Instant now,
            List<UUID> additionalMembers, Integer guests) {
        MatchBallotCloseDataValue record = closes.closeRecord(match.teamId(), match.id())
                .orElseThrow(() -> new BusinessException(ErrorCode.PROPOSAL_INPUTS_UNAVAILABLE));
        TeamWithMembersInfo team = permissions.requireAdminTeam(match.teamId());
        List<MatchRosterEntryDataValue> roster = fillInRoster(record.roster(), team, additionalMembers);
        List<MatchRosterEntryDataValue> withGuests = new ArrayList<>(roster);
        for (int i = 0; i < guests; i++) {
            withGuests.add(new MatchRosterEntryDataValue(null, GUEST_FULL_NAME, null,
                    MatchRosterRole.GUEST.name()));
        }
        int size = withGuests.size();
        if (!settings.isActivePreset(size)) {
            // A confirmed match always matches one ACTIVE preset — the
            // honest rejection leaves the state untouched.
            throw new BusinessException(ErrorCode.MATCH_SIZE_NOT_A_PRESET);
        }
        // The fill-in roster is captured as a NEW close (new closedAt — the
        // record is replaced) and the close event re-published, so the proposal
        // regenerates from the fill-in roster through the same eligibility
        // machinery as any close.
        closes.capture(match.id(), now, List.copyOf(withGuests));
        var aggregate = Match.from(match);
        aggregate.confirmManual(size, now);
        matches.save(aggregate.toData());
        events.publish(new MatchBallotClosed(match.teamId(), match.id(), now));
        return mutations.view(aggregate.toData(), admin, now);
    }

    /// Added members must be current teammates, not already rostered, distinct.
    private List<MatchRosterEntryDataValue> fillInRoster(List<MatchRosterEntryDataValue> captured,
            TeamWithMembersInfo team, List<UUID> additionalMembers) {
        Set<UUID> rostered = new HashSet<>(captured.stream()
                .map(MatchRosterEntryDataValue::profileId).filter(id -> id != null).toList());
        List<MatchRosterEntryDataValue> roster = new ArrayList<>(captured);
        for (UUID memberId : additionalMembers) {
            if (!rostered.add(memberId)) {
                throw new BusinessException(ErrorCode.MATCH_FILL_IN_INVALID);
            }
            TeamMemberInfo member = team.members().stream()
                    .filter(candidate -> candidate.profileId().equals(memberId)).findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.MATCH_FILL_IN_INVALID));
            roster.add(new MatchRosterEntryDataValue(memberId, member.fullName(), clock.instant()
                    .truncatedTo(ChronoUnit.MICROS), MatchRosterRole.SQUAD.name()));
        }
        return roster;
    }

    @Override
    public MatchInfo cancel(UUID teamId, UUID matchId) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            MatchMutations.requireBeforeKickOff(match, now);
            requireMutable(match);
            var aggregate = Match.from(match);
            aggregate.cancel(now);
            matches.save(aggregate.toData());
            return mutations.view(aggregate.toData(), admin, now);
        });
    }

    @Override
    public MatchInfo replaceRosterMember(UUID teamId, UUID matchId, UUID outProfileId,
            UUID inProfileId) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            MatchDataValue match = mutations.lockedMatch(teamId, matchId);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            MatchMutations.requireBeforeKickOff(match, now);
            if (!MatchStatus.CONFIRMED.name().equals(match.status())) {
                throw new BusinessException(ErrorCode.MATCH_REPLACE_INVALID);
            }
            MatchBallotCloseDataValue record = closes.closeRecord(teamId, matchId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.MATCH_REPLACE_INVALID));
            var entries = new ArrayList<>(record.roster());
            var out = entries.stream()
                    .filter(entry -> outProfileId.equals(entry.profileId())).findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.MATCH_REPLACE_INVALID));
            MatchRosterEntryDataValue replacement;
            if (inProfileId == null) {
                replacement = new MatchRosterEntryDataValue(null, GUEST_FULL_NAME, null,
                        MatchRosterRole.GUEST.name());
            } else {
                if (inProfileId.equals(outProfileId)
                        || entries.stream().anyMatch(entry -> inProfileId.equals(entry.profileId()))) {
                    throw new BusinessException(ErrorCode.MATCH_REPLACE_INVALID);
                }
                TeamWithMembersInfo team = permissions.requireAdminTeam(teamId);
                var member = team.members().stream()
                        .filter(candidate -> candidate.profileId().equals(inProfileId)).findFirst()
                        .orElseThrow(() -> new BusinessException(ErrorCode.MATCH_REPLACE_INVALID));
                replacement = new MatchRosterEntryDataValue(inProfileId, member.fullName(), now,
                        MatchRosterRole.SQUAD.name());
            }
            entries.set(entries.indexOf(out), replacement);
            // States stay unchanged; the NEW capture (later closedAt)
            // re-publishes the close event — the proposal retrigger.
            closes.capture(matchId, now, List.copyOf(entries));
            events.publish(new MatchBallotClosed(teamId, matchId, now));            return mutations.view(match, admin, now);
        });
    }

    /// The live roster as close-roster entries (roles per the confirmed size).
    private List<MatchRosterEntryDataValue> rosterEntries(UUID matchId, Integer confirmedSize) {
        var liveRoster = ballots.liveRosters(List.of(matchId))
                .getOrDefault(matchId, List.of()).stream()
                .filter(row -> row.fullName() != null).toList();
        return new MatchCloseRosters(liveRoster, confirmedSize).roster();
    }

    private static void requireMutable(MatchDataValue match) {
        if (MatchStatus.CANCELLED.name().equals(match.status())
                || MatchStatus.COMPLETED.name().equals(match.status())) {
            throw new BusinessException(ErrorCode.MATCH_IMMUTABLE);
        }
    }
}
