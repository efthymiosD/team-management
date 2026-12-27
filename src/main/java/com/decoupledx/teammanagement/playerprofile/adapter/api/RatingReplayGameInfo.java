package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record RatingReplayGameInfo(String sourceKey, Instant playedAt, boolean eligible,
        int scoreA, int scoreB, List<UUID> sideA, List<UUID> sideB, long guestsA, long guestsB) {
    public RatingReplayGameInfo {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
