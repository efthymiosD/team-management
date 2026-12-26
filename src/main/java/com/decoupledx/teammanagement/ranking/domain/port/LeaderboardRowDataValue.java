package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

public record LeaderboardRowDataValue(UUID profileId, String fullName, Integer rank,
        int games, int wins, int draws, int losses, int points, int winRatePermille,
        int careerPoints, String careerTier) {
}
