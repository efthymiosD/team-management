package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.math.BigDecimal;

public record RatingForecastDataValue(double aWins, double draw, double bWins) {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal[] BANDS = { new BigDecimal("0.02"), new BigDecimal("0.05"), new BigDecimal("0.10") };

    public double expectedScoreA() {
        return aWins + 0.5 * draw;
    }

    public BigDecimal symmetricGap() {
        return BigDecimal.valueOf(aWins).subtract(BigDecimal.valueOf(bWins)).abs().divide(TWO);
    }

    public static int balanceBand(BigDecimal gap) {
        for (int i = 0; i < BANDS.length; i++) {
            if (gap.compareTo(BANDS[i]) <= 0) {
                return i + 1;
            }
        }
        return BANDS.length + 1;
    }
}
