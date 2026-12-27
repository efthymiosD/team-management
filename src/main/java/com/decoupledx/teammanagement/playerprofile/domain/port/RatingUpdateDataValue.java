package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;

public record RatingUpdateDataValue(String modelIdentifier, String parameterVersion, double weight,
        List<RatingEstimateDataValue> sideA, List<RatingEstimateDataValue> sideB) {

    public RatingUpdateDataValue {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
    }
}
