package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.UUID;

public record RatingReplayEntryDataValue(UUID profileId, String track, RatingEstimateDataValue estimate,
        RatingProjectionDataValue projection) {
}
