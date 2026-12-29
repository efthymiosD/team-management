package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;

/// Pure internal match calculations; side lists are frozen pre-match estimates.
/// Only named slots are returned, in their original order. Nothing is published or stored.
public interface RatingCalculation {

    RatingEstimateDataValue initialEstimate();

    String replayModelVersion();

    RatingForecastDataValue forecast(RatingSideDataValue sideA, RatingSideDataValue sideB);

    RatingForecastDataValue forecastAtVersion(String version, List<RatingEstimateDataValue> sideA,
            List<RatingEstimateDataValue> sideB);

    RatingUpdateDataValue classic(RatingSideDataValue sideA, RatingSideDataValue sideB, int scoreA, int scoreB);

    RatingUpdateDataValue constantDamped(RatingSideDataValue sideA, RatingSideDataValue sideB, int scoreA, int scoreB);

    RatingUpdateDataValue scoreMarginWeighted(RatingSideDataValue sideA, RatingSideDataValue sideB, int scoreA, int scoreB);
}
