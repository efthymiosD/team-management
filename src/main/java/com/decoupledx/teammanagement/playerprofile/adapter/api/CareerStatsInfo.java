package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.util.UUID;

public record CareerStatsInfo(UUID profileId, String fullName, int games, int wins,
        int draws, int losses, int points) {
}
