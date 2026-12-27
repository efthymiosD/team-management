package com.decoupledx.teammanagement.playerprofile.domain.port;

public record RatingForecastDataValue(double aWins, double draw, double bWins) {

    public double expectedScoreA() {
        return aWins + 0.5 * draw;
    }
}
