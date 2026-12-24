package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * The result-recording payload: the final score (nonnegative integers) and
 * both sides as frozen-roster profile ids. An EMPTY side is a domain
 * rejection (400 RESULT_SIDES_INVALID); an absent field is a validation
 * failure (422).
 */
record RecordResultRequest(
        @NotNull @Min(0) Integer scoreA,
        @NotNull @Min(0) Integer scoreB,
        @NotNull List<UUID> sideA,
        @NotNull List<UUID> sideB) {
}
