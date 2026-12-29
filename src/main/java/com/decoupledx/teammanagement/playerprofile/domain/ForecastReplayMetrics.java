package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayMetricDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingForecastDataValue;
import java.util.Map;
import java.util.TreeMap;

final class ForecastReplayMetrics {

    private final Map<Integer, ForecastCalibration> calibration = new TreeMap<>();
    private int count;
    private double squaredError;
    private double brier;
    private double meanDelta;
    private double deltaM2;

    void add(int outcome, RatingForecastDataValue forecast) {
        double actual = (outcome + 1) * 0.5;
        double expected = forecast == null ? 0.5 : forecast.expectedScoreA();
        double error = square(expected - actual);
        count++;
        squaredError += error;
        double delta = error - square(0.5 - actual);
        double drift = delta - meanDelta;
        meanDelta += drift / count;
        deltaM2 += drift * (delta - meanDelta);
        if (forecast != null) {
            addCalibration(outcome, forecast);
        }
    }

    private void addCalibration(int outcome, RatingForecastDataValue forecast) {
        brier += square(forecast.aWins() - (outcome > 0 ? 1 : 0))
                + square(forecast.draw() - (outcome == 0 ? 1 : 0))
                + square(forecast.bWins() - (outcome < 0 ? 1 : 0));
        int band = RatingForecastDataValue.balanceBand(forecast.symmetricGap());
        calibration.computeIfAbsent(band, ignored -> new ForecastCalibration()).add(forecast, outcome);
    }

    ForecastReplayMetricDataValue summarize(ForecastReplayModel model) {
        return new ForecastReplayMetricDataValue(model.version, count, count == 0 ? null : squaredError / count,
                count < 2 ? null : Math.sqrt(deltaM2 / (count - 1) / count),
                calibration.isEmpty() ? null : brier / count, calibration.entrySet().stream()
                .map(row -> row.getValue().summarize(row.getKey())).toList());
    }

    private static double square(double value) {
        return value * value;
    }
}
