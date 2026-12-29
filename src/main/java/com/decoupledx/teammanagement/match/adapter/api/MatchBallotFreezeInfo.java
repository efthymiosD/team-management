package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MatchBallotFreezeInfo(UUID matchId, UUID teamId, Instant cutoffAt, Instant frozenAt, Instant kickoffAt,
        int requiredTeamSize, List<MatchParticipantInfo> roster) {

    public MatchBallotFreezeInfo {
        roster = List.copyOf(roster);
    }
}
