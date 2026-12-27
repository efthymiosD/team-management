package com.decoupledx.teammanagement.playerprofile.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.util.List;
import java.util.UUID;

public record RatingProfileDataValue(UUID profileId, RatingEstimateDataValue estimate,
        List<PreferredPosition> preferredPositions, RatingProjectionDataValue projection) {

    public RatingProfileDataValue {
        preferredPositions = List.copyOf(preferredPositions);
    }
}
