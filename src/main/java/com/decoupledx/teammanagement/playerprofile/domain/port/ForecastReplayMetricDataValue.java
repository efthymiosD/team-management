package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;

public record ForecastReplayMetricDataValue(String model, int predictions, Double expectedScoreMse,
        Double pairedDeltaStandardError, Double brier, List<ForecastBandCalibrationDataValue> calibration) {
    public ForecastReplayMetricDataValue {
        calibration = List.copyOf(calibration);
    }
}
