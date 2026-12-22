package com.decoupledx.teammanagement.competition.domain.port;

import java.util.UUID;

/**
 * A season-scoped ranking counter row: recomputed from results in the
 * result-write transaction;
 * `registrationOrder` is allocated once per (team, player) and never
 * reassigned.
 */
public record PlayerStatsDataValue(
        UUID teamId,
        UUID seasonId,
        UUID profileId,
        String fullName,
        int games,
        int wins,
        int draws,
        int losses,
        int points,
        long registrationOrder,
        long version) {
}
