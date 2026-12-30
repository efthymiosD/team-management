package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultDeleted;
import com.decoupledx.teammanagement.match.adapter.api.ResultEdited;
import com.decoupledx.teammanagement.match.adapter.api.ResultRecorded;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import com.decoupledx.teammanagement.match.domain.port.ResultRecordingService;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamWithMembersInfo;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ResultRecordingServiceImpl implements ResultRecordingService {

    private final MatchPermissionsService permissions;
    private final MatchQueryService query;
    private final SeasonApi seasons;
    private final MatchResultRepository results;
    private final RatingFactsRepository facts;
    private final MatchBallotCloseRepository closes;
    private final MatchRepository matches;
    private final MatchBallotSettings settings;
    private final MatchViewsService views;
    private final DomainEventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    @Override
    public MatchResultDataValue record(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB, int guestsA, int guestsB) {
        TeamWithMembersInfo team = permissions.requireAdminTeam(teamId);
        UUID admin = permissions.mine(team).profileId();
        return tx.run(() -> {
            facts.lockRevision();
            MatchInfo match = query.detail(teamId, matchId);
            Instant now = clock.instant();
            requireMatchEnded(match, now);
            requirePlayable(match);
            ResultLineup lineup = ResultLineup.actual(
                    reportingRoster(teamId, matchId, match), team.members(), sideA, sideB, guestsA, guestsB,
                    guestBound(match));
            SeasonInfo season = lockSeasonForNewResult(teamId, matchId);
            requireNotCompleted(match);
            MatchResult aggregate = MatchResult.record(matchId, teamId, season.seasonId(),
                    scoreA, scoreB, lineup, admin, now);
            MatchResultDataValue saved = closeProposalsAndSave(aggregate, match.startsAt(), guestsA, guestsB);
            stampCompleted(matchId, now);
            facts.advanceRevision();
            publishRecorded(saved, admin);
            return saved;
        });
    }

    @Override
    public MatchResultDataValue edit(UUID teamId, UUID matchId, int scoreA, int scoreB,
            long version) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            facts.lockRevision();
            seasons.lockOpenSeasonForTeam(teamId);
            MatchResultDataValue existing = existing(teamId, matchId);
            MatchResult aggregate = MatchResult.from(existing);
            aggregate.editScores(scoreA, scoreB, admin, clock.instant());
            MatchResultDataValue updated = results.editScores(existing.id(), scoreA, scoreB,
                    admin, clock.instant(), version);
            if (updated == null) {
                throw new BusinessException(ErrorCode.RESULT_EDIT_CONFLICT);
            }
            facts.advanceRevision();
            events.publish(new ResultEdited(updated.id(), updated.teamId(), updated.seasonId(),
                    updated.matchId(), updated.datasetId(), updated.sourceRow(), admin,
                    updated.updatedAt()));
            return GuestSlots.balanceAppResult(updated);
        });
    }

    @Override
    public MatchResultDataValue delete(UUID teamId, UUID matchId) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            facts.lockRevision();
            seasons.lockOpenSeasonForTeam(teamId);
            MatchResultDataValue existing = existing(teamId, matchId);
            closes.closeProposals(matchId, existing.createdAt());
            results.delete(existing.id());
            facts.advanceRevision();
            events.publish(new ResultDeleted(existing.id(), existing.teamId(), existing.seasonId(),
                    existing.matchId(), existing.datasetId(), existing.sourceRow(), admin,
                    existing.updatedAt()));
            return existing;
        });
    }

    @Override
    public MatchResultDataValue byMatch(UUID teamId, UUID matchId) {
        permissions.requireMatchMember(teamId);
        return tx.runReadOnly(() -> results.findByMatch(matchId)
                .filter(result -> result.teamId().equals(teamId))
                .map(GuestSlots::balanceAppResult))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));
    }

    private static void requireMatchEnded(MatchInfo match, Instant now) {
        if (now.isBefore(match.startsAt())) {
            throw new BusinessException(ErrorCode.MATCH_KICKED_OFF);
        }
        if (now.isBefore(match.matchEndInstant())) {
            throw new BusinessException(ErrorCode.MATCH_NOT_ENDED);
        }
    }

    /// Only a CONFIRMED match plays: a DRAFT match auto-cancels at start.
    private static void requirePlayable(MatchInfo match) {
        if (MatchStatus.CANCELLED.name().equals(match.status())) {
            throw new BusinessException(ErrorCode.MATCH_IMMUTABLE);
        }
        if (MatchStatus.DRAFT.name().equals(match.status())) {
            throw new BusinessException(ErrorCode.MATCH_NOT_CONFIRMED);
        }
        // COMPLETED falls through: the one-per-match duplicate check fires
        // first (RESULT_ALREADY_RECORDED — the honest conflict).
    }

    private static void requireNotCompleted(MatchInfo match) {
        if (MatchStatus.COMPLETED.name().equals(match.status())) {
            throw new BusinessException(ErrorCode.MATCH_IMMUTABLE);
        }
    }

    /// Guests per side are bounded by the confirmed size.
    private int guestBound(MatchInfo match) {
        return match.confirmedSize() != null ? match.confirmedSize() : settings.smallestPreset();
    }

    private void stampCompleted(UUID matchId, Instant now) {
        var match = matches.lock(matchId);
        var aggregate = Match.from(match);
        aggregate.complete();
        matches.save(aggregate.toData());
    }

    private List<MatchParticipantInfo> reportingRoster(UUID teamId, UUID matchId, MatchInfo match) {
        // The captured close roster is the reporting source; a confirmed
        // match with a missed capture falls back to its kick-off snapshot.
        return closes.closeRecord(teamId, matchId)
                .map(record -> views.participants(record.roster().stream()
                        .filter(entry -> entry.profileId() != null)
                        .map(entry -> new MatchParticipantDataValue(entry.profileId(),
                                entry.fullName(), entry.votedAt()))
                        .toList()))
                .orElseGet(() -> match.participants() == null ? List.of() : match.participants());
    }

    private SeasonInfo lockSeasonForNewResult(UUID teamId, UUID matchId) {
        SeasonInfo season = seasons.lockOpenSeasonForTeam(teamId);
        if (results.findByMatch(matchId).isPresent()) {
            throw new BusinessException(ErrorCode.RESULT_ALREADY_RECORDED);
        }
        return season;
    }

    private MatchResultDataValue closeProposalsAndSave(MatchResult result, Instant startsAt, int guestsA, int guestsB) {
        closes.closeProposals(result.getMatchId(), result.getCreatedAt());
        var balanced = GuestSlots.balanceAppResult(result.toData().withGuests(guestsA, guestsB));
        return results.saveAppResult(balanced, startsAt);
    }

    private void publishRecorded(MatchResultDataValue saved, UUID admin) {
        events.publish(new ResultRecorded(saved.id(), saved.teamId(), saved.seasonId(),
                saved.matchId(), saved.datasetId(), saved.sourceRow(), admin, saved.createdAt()));
    }

    private MatchResultDataValue existing(UUID teamId, UUID matchId) {
        return results.findByMatch(matchId)
                .filter(result -> result.teamId().equals(teamId))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));
    }
}
