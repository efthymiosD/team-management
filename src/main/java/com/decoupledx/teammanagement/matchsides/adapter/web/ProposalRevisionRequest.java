package com.decoupledx.teammanagement.matchsides.adapter.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

record ProposalRevisionRequest(@NotNull @PositiveOrZero Long revision) {
}
