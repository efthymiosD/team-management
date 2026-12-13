package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * The creation payload (D-P04): {@code closesAt} NULL/omitted = close at the
 * match start (D12 default); a close after the start is a DOMAIN rejection
 * (400 MATCH_DEADLINE_INVALID — cross-field, beyond bean validation).
 */
record MatchCreateRequest(
        @NotNull Instant startsAt,
        Instant closesAt,
        @Size(max = 200) String label,
        @NotNull Integer requiredTeamSize) {
}
