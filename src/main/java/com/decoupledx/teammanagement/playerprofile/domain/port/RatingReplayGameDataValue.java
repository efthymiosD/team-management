package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RatingReplayGameDataValue(String sourceKey, Instant playedAt, boolean eligible,
        int scoreA, int scoreB, List<UUID> sideA, List<UUID> sideB, long guestsA, long guestsB) {
    public RatingReplayGameDataValue {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }

    public RatingReplayGameDataValue withSides(List<UUID> canonicalA, List<UUID> canonicalB) {
        return new RatingReplayGameDataValue(sourceKey, playedAt, eligible, scoreA, scoreB,
                canonicalA, canonicalB, guestsA, guestsB);
    }
}
