package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * The creation payload: the close is a duration PRESET —
 * optional, the KICKOFF default; the server resolves the instant
 * (starts_at − duration). An unknown preset string is a DOMAIN rejection
 * (400 VALIDATION_FAILED). The match duration is REQUIRED (one of the
 * configured presets — missing → 422 bean validation, out-of-set → 400
 * listing the options). Missing size → 422 (bean validation).
 */
record MatchCreateRequest(
        @NotNull Instant startsAt,
        String closesPreset,
        @Size(max = 200) String label,
        @NotNull Integer requiredTeamSize,
        @NotNull Integer durationMinutes) {
}
