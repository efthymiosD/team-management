package com.decoupledx.teammanagement.ranking.adapter.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.UUID;

/// One leaderboard row; `power` is the member-visible display-time CURRENT
/// power (FEAT-004) — server-computed, NON_NULL (absent when hidden), never a
/// link or id. All other fields keep their exact shipped shape.
public record LeaderboardRowInfo(UUID profileId, String fullName, Integer rank,
        int games, int wins, int draws, int losses, int points, int roundedWinRatePermille,
        BigDecimal winPercentage, int careerPoints, String careerTier,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer power) {
}
