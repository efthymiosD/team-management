package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.NotNull;

/**
 * The admin size-change payload (D-P04): a missing size fails bean
 * validation (422); an out-of-set size is the DOMAIN rejection (400) —
 * evaluated before the D11 lower bound.
 */
record MatchTeamSizeChangeRequest(
        @NotNull Integer requiredTeamSize) {
}
