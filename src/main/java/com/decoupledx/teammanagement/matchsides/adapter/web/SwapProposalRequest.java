package com.decoupledx.teammanagement.matchsides.adapter.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.UUID;

record SwapProposalRequest(@NotNull @PositiveOrZero Long revision, @NotNull UUID playerA, @NotNull UUID playerB) {
}
