package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingForecastInfo;
import java.math.BigDecimal;

public record CandidateScoreDataValue(int band, BigDecimal gap, int keepers, int otherPositions,
        BigDecimal variance, long pairing, long rotation, RatingForecastInfo forecast) {}
