package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/// The match module's API-view factory: maps port data to the adapter/api
/// shapes. The state fields (votingOpen, confirmed, …) are evaluated from the
/// stored row + the caller's clock instant — the lazy evaluation point stays
/// in the domain, never in the view consumers.
class MatchViewsService {

    /// The view of a freshly created match: no ballots, unconfirmed, vote live.
    MatchInfo created(MatchDataValue data, Instant now) {
        return view(data, false, 0, List.of(), null, now);
    }

    /// The team's matches (closest kick-off first): the live opt-in state
    /// pre-kick-off, the frozen snapshot list post-kick-off — snapshots
    /// were batch-loaded for the kicked-off matches only.
    List<MatchInfo> list(List<MatchDataValue> teamMatches, Map<UUID, Integer> ballotCounts,
            Set<UUID> viewerBallotMatchIds, Map<UUID, List<MatchParticipantDataValue>> liveRosters,
            Map<UUID, List<MatchParticipantDataValue>> snapshotsByMatch, Instant now) {
        return teamMatches.stream()
                .map(match -> view(match, viewerBallotMatchIds.contains(match.id()),
                        ballotCounts.getOrDefault(match.id(), 0),
                        liveRosters.getOrDefault(match.id(), List.of()),
                        snapshotsByMatch.get(match.id()), now))
                .toList();
    }

    /// One match's member-facing view with the caller-loaded ballot facts.
    MatchInfo detail(MatchDataValue match, boolean myBallot, int participantCount,
            List<MatchParticipantDataValue> voters, List<MatchParticipantDataValue> snapshot,
            Instant now) {
        return view(match, myBallot, participantCount, voters, snapshot, now);
    }

    private MatchInfo view(MatchDataValue match, boolean myBallot, int participantCount,
            List<MatchParticipantDataValue> voters, List<MatchParticipantDataValue> snapshot,
            Instant now) {
        boolean kickedOff = !now.isBefore(match.startsAt());
        List<MatchParticipantInfo> participants = null;
        if (kickedOff && snapshot != null) {
            participants = participants(snapshot);
        }
        MatchTeamSize size = match.confirmedSize() == null ? null
                : MatchTeamSize.from(match.confirmedSize());
        return new MatchInfo(match.id(), match.label(), match.startsAt(), match.votingClosesAt(),
                match.status(), match.ballotState(),
                votingOpen(match, now), myBallot, participantCount, match.confirmedSize(),
                match.durationMinutes(),
                match.startsAt().plus(match.durationMinutes(), ChronoUnit.MINUTES),
                match.confirmedAt() != null, match.confirmationSource(),
                match.cancelledAt(), size == null ? null : size.sideStructure(),
                participants(voters), participants);
    }

    private boolean votingOpen(MatchDataValue match, Instant now) {
        if (!MatchStatus.DRAFT.name().equals(match.status())
                || BallotState.CLOSED.name().equals(match.ballotState())) {
            return false;
        }
        return now.isBefore(match.votingClosesAt());
    }

    List<MatchParticipantInfo> participants(List<MatchParticipantDataValue> rows) {
        return rows == null ? List.of() : rows.stream()
                .map(row -> new MatchParticipantInfo(row.profileId(), row.fullName(), row.votedAt()))
                .toList();
    }
}
