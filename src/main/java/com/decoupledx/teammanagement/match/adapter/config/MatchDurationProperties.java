package com.decoupledx.teammanagement.match.adapter.config;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/// The match duration configuration: presets generate from `min` by
/// `step` increments up to `max` (inclusive) — e.g. 60/150/30 →
/// [60, 90, 120, 150]. Fail-fast binding (a config defect is a boot
/// failure): min ≥ 1, max ≥ min, step ≥ 1 and step must divide the range
/// cleanly so the last preset lands exactly on max.
@ConfigurationProperties("app.match.duration")
public record MatchDurationProperties(Integer minMinutes, Integer maxMinutes,
        Integer stepMinutes) {

    public MatchDurationProperties {
        if (minMinutes == null || minMinutes < 1) {
            throw new IllegalStateException(
                    "app.match.duration.min-minutes must be a positive number of minutes");
        }
        if (maxMinutes == null || maxMinutes < minMinutes) {
            throw new IllegalStateException(
                    "app.match.duration.max-minutes must be ≥ min-minutes");
        }
        if (stepMinutes == null || stepMinutes < 1) {
            throw new IllegalStateException(
                    "app.match.duration.step-minutes must be a positive number of minutes");
        }
        if ((maxMinutes - minMinutes) % stepMinutes != 0) {
            throw new IllegalStateException(
                    "app.match.duration.step-minutes must divide the min..max range cleanly");
        }
    }

    public List<Integer> presets() {
        List<Integer> presets = new ArrayList<>();
        for (int minutes = minMinutes; minutes <= maxMinutes; minutes += stepMinutes) {
            presets.add(minutes);
        }
        return presets;
    }
}
