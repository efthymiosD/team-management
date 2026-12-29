package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastBandCalibrationDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingForecastDataValue;

final class ForecastCalibration {

    private int count;
    private double aWins;
    private double draw;
    private double bWins;
    private int wins;
    private int draws;
    private int losses;

    void add(RatingForecastDataValue forecast, int outcome) {
        count++;
        aWins += forecast.aWins();
        draw += forecast.draw();
        bWins += forecast.bWins();
        wins += outcome > 0 ? 1 : 0;
        draws += outcome == 0 ? 1 : 0;
        losses += outcome < 0 ? 1 : 0;
    }

    ForecastBandCalibrationDataValue summarize(int band) {
        return new ForecastBandCalibrationDataValue(band, count,
                new RatingForecastDataValue(aWins / count, draw / count, bWins / count),
                new RatingForecastDataValue((double) wins / count, (double) draws / count, (double) losses / count));
    }
}
