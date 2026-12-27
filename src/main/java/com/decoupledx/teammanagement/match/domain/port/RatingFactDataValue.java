package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RatingFactDataValue(String sourceKey, Instant playedAt, String format, boolean eligible,
        int scoreA, int scoreB, List<UUID> sideA, List<UUID> sideB, long guestsA, long guestsB) {
    public RatingFactDataValue {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }

    public RatingFactDataValue withGuests(long a, long b) {
        if (a == guestsA && b == guestsB) {
            return this;
        }
        return new RatingFactDataValue(sourceKey, playedAt, format, eligible, scoreA, scoreB, sideA, sideB, a, b);
    }
}
