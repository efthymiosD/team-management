package com.decoupledx.teammanagement.playerprofile.domain.port;

public record ForecastReplayReportDataValue(String ratingVersion, long missingOrIneligible,
        ForecastReplayCohortDataValue ordinary, ForecastReplayCohortDataValue completeNamed) {}
