package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.time.Instant;

public record RatingProjectionDataValue(long ratedAppearances, Instant lastPlayedAt, long revision,
        String modelIdentifier, String parameterVersion) {
}
