package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The match module's API-view factory: maps port data to the adapter/api
 * shapes. The state fields (votingOpen, confirmed, …) are evaluated from the
 * stored row + the caller's clock instant — the lazy evaluation point stays
 * in the domain, never in the view consumers.
 */
class MatchViewsService {

    /** The view of a freshly created match: no ballots, unconfirmed, vote live. */
    MatchInfo created(MatchDataValue data, Instant now) {
        return view(data, false, 0, null, now);
    }

    /**
     * The team's matches (closest kick-off first): the live opt-in state
     * pre-kick-off, the frozen snapshot list post-kick-off — snapshots
     * were batch-loaded for the kicked-off matches only.
     */
    List<MatchInfo> list(List<MatchDataValue> teamMatches, Map<UUID, Integer> ballotCounts,
            Set<UUID> viewerBallotMatchIds,
            Map<UUID, List<MatchParticipantDataValue>> snapshotsByMatch, Instant now) {
        return teamMatches.stream()
                .map(match -> view(match, viewerBallotMatchIds.contains(match.id()),
                        ballotCounts.getOrDefault(match.id(), 0),
                        snapshotsByMatch.get(match.id()), now))
                .toList();
    }

    /** One match's member-facing view with the caller-loaded ballot facts. */
    MatchInfo detail(MatchDataValue match, boolean myBallot, int participantCount,
            List<MatchParticipantDataValue> snapshot, Instant now) {
        return view(match, myBallot, participantCount, snapshot, now);
    }

    private MatchInfo view(MatchDataValue match, boolean myBallot, int participantCount,
            List<MatchParticipantDataValue> snapshot, Instant now) {
        boolean kickedOff = !now.isBefore(match.startsAt());
        List<MatchParticipantInfo> participants = null;
        if (kickedOff && snapshot != null) {
            participants = participants(snapshot);
        }
        return new MatchInfo(match.id(), match.label(), match.startsAt(), match.votingClosesAt(),
                match.confirmedAt() == null && now.isBefore(match.votingClosesAt()),
                myBallot, participantCount, match.requiredTeamSize(), match.durationMinutes(),
                match.startsAt().plus(match.durationMinutes(),
                        java.time.temporal.ChronoUnit.MINUTES),
                match.confirmedAt() != null, match.confirmationSource(),
                MatchTeamSize.of(match.requiredTeamSize()).sideStructure(), participants);
    }

    List<MatchParticipantInfo> participants(List<MatchParticipantDataValue> rows) {
        return rows.stream()
                .map(row -> new MatchParticipantInfo(row.profileId(), row.fullName(), row.votedAt()))
                .toList();
    }
}
