package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MatchBallotCloseInfo(
        UUID matchId,
        UUID teamId,
        Instant closedAt,
        Instant kickoffAt,
        Integer confirmedSize,
        List<MatchParticipantInfo> roster) {

    public MatchBallotCloseInfo {
        roster = List.copyOf(roster);
    }
}
