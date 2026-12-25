package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.config.MatchDurationProperties;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.List;

/// The match duration rules (framework-free, built from the configured
/// presets): EVERY match runs one of the configured preset durations (no
/// open-ended matches); the presets generate from min by step up to max.
public record MatchDurationRules(List<Integer> presets) {

    MatchDurationRules(MatchDurationProperties properties) {
        this(List.copyOf(properties.presets()));
    }

    /// The configured preset list, ascending (the webui form's options).
    @Override
    public List<Integer> presets() {
        return presets;
    }

    public Integer validate(Integer durationMinutes) {
        if (durationMinutes == null || !presets.contains(durationMinutes)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "durationMinutes must be one of the configured presets " + presets);
        }
        return durationMinutes;
    }
}
