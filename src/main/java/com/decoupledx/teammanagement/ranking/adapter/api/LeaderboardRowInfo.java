package com.decoupledx.teammanagement.ranking.adapter.api;

import java.math.BigDecimal;
import java.util.UUID;

public record LeaderboardRowInfo(UUID profileId, String fullName, Integer rank,
        int games, int wins, int draws, int losses, int points, int roundedWinRatePermille,
        BigDecimal winPercentage, int careerPoints, String careerTier) {
}
