package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MatchBallotFreezeDataValue(UUID matchId, UUID teamId, Instant cutoffAt, Instant frozenAt, Instant kickoffAt,
        int requiredTeamSize, List<MatchParticipantDataValue> roster) {

    public MatchBallotFreezeDataValue {
        roster = List.copyOf(roster);
    }
}
