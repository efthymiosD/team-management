package com.decoupledx.teammanagement.matchsides.adapter.web;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

record SwapProposalRequest(@NotNull UUID playerA, @NotNull UUID playerB) {
}
