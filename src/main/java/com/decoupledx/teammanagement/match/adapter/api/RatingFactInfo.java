package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RatingFactInfo(String sourceKey, Instant playedAt, String format, boolean eligible,
        int scoreA, int scoreB, List<UUID> sideA, List<UUID> sideB, long guestsA, long guestsB) {
    public RatingFactInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
