package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingForecastInfo;

public record ShadowPlayedForecastDataValue(RatingForecastInfo forecast, int outcome,
        double expectedScoreSquaredError, double brier) {}
