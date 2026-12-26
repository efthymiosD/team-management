package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.UUID;

public record CareerStatsDataValue(UUID profileId, String fullName, int games, int wins,
        int draws, int losses, int points) {
}
