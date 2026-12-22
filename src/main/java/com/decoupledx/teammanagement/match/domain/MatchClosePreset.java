package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Duration;
import java.time.Instant;

/**
 * When voting closes, relative to kick-off (plan-v5 REQ-20): the creator
 * picks the preset, the SERVER resolves the close instant
 * (`starts_at − duration`) and persists both the instant and the preset as
 * the audit of the choice. Unknown values are a request-validation failure
 * (400 VALIDATION_FAILED — BV-042).
 */
public enum MatchClosePreset {

    KICKOFF(Duration.ZERO),
    ONE_HOUR(Duration.ofHours(1)),
    TWO_HOURS(Duration.ofHours(2)),
    SIX_HOURS(Duration.ofHours(6)),
    TWENTY_FOUR_HOURS(Duration.ofHours(24));

    private final Duration duration;

    MatchClosePreset(Duration duration) {
        this.duration = duration;
    }

    Duration duration() {
        return duration;
    }

    /** The resolved voting close: `starts_at − duration` (KICKOFF → starts_at). */
    Instant resolveClose(Instant startsAt) {
        return startsAt.minus(duration);
    }

    /** Absent/blank → the KICKOFF default (D12 retained); unknown → 400 VALIDATION_FAILED. */
    static MatchClosePreset from(String raw) {
        if (raw == null || raw.isBlank()) {
            return KICKOFF;
        }
        try {
            return valueOf(raw);
        } catch (IllegalArgumentException unknown) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
    }
}
