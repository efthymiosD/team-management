package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistence port for the season standings projection ({@code player_stats}):
 * recomputed from source inside the derivation (replace semantics, same-source
 * idempotence). {@code registrationOrder} is allocated once per (team, player)
 * and never reassigned. The career accumulator lives in playerprofile.
 */
public interface StatsRepository {

    /** The season's stats rows (the season leaderboard's read model). */
    List<PlayerStatsDataValue> seasonOfTeam(UUID teamId, UUID seasonId);

    /** The per-profile registration orders already allocated for the team. */
    Map<UUID, Long> registrationOrders(UUID teamId);

    /** Deletes the season's rows and inserts the recomputed set. */
    void replaceSeasonRows(UUID seasonId, List<PlayerStatsDataValue> rows);
}
