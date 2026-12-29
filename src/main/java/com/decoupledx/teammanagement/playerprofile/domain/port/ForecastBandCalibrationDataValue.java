package com.decoupledx.teammanagement.playerprofile.domain.port;

public record ForecastBandCalibrationDataValue(int band, int matches,
        RatingForecastDataValue meanForecast, RatingForecastDataValue observedFrequencies) {}
