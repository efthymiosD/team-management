package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingForecastDataValue;
import java.math.BigDecimal;

public record RatingForecastInfo(double aWins, double draw, double bWins) {

    public BigDecimal symmetricGap() {
        return new RatingForecastDataValue(aWins, draw, bWins).symmetricGap();
    }

    public static int balanceBand(BigDecimal gap) {
        return RatingForecastDataValue.balanceBand(gap);
    }
}
