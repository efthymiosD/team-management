package com.decoupledx.teammanagement.competition.domain.port;

import java.util.UUID;

/**
 * The cross-season career accumulator per (team, player): recomputed as the
 * sum over the team's season stats rows in the same recalculation
 * transaction (same-source idempotence — never replayed on top of totals).
 * The persistent tier derives read-time from `points`.
 */
public record CareerStatsDataValue(
        UUID teamId,
        UUID profileId,
        String fullName,
        int games,
        int wins,
        int draws,
        int losses,
        int points,
        long version) {
}
