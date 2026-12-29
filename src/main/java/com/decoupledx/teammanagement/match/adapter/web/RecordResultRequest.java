package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

record RecordResultRequest(
        @NotNull @Min(0) Integer scoreA,
        @NotNull @Min(0) Integer scoreB,
        @NotNull List<UUID> sideA,
        @NotNull List<UUID> sideB,
        int guestsA,
        int guestsB) {
}
