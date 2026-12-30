package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MatchBallotCloseDataValue(
        UUID matchId,
        UUID teamId,
        Instant closedAt,
        Instant kickoffAt,
        Integer confirmedSize,
        List<MatchRosterEntryDataValue> roster) {

    public MatchBallotCloseDataValue {
        roster = List.copyOf(roster);
    }
}
