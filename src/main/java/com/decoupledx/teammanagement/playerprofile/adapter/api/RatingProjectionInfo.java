package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.time.Instant;

public record RatingProjectionInfo(long ratedAppearances, Instant lastPlayedAt, long revision,
        String modelIdentifier, String parameterVersion) {}
