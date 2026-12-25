package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * The score-edit payload: the new nonnegative score plus the version the
 * edit was based on (the concurrent-edit conflict guard).
 */
record EditResultRequest(
        @NotNull @Min(0) Integer scoreA,
        @NotNull @Min(0) Integer scoreB,
        @NotNull Long version) {
}
