package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;

public record ForecastReplayCohortDataValue(int matches, long guestSlots, List<ForecastReplayMetricDataValue> models) {
    public ForecastReplayCohortDataValue {
        models = List.copyOf(models);
    }
}
