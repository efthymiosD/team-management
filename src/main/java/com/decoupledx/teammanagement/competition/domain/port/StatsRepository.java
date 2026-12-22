package com.decoupledx.teammanagement.competition.domain.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistence port for the stats projections: season-scoped ranking counters
 * and the cross-season career accumulator, plus the per-(team, player)
 * registration order (allocated once, never reassigned).
 */
public interface StatsRepository {

    /** The team's season stats rows, any season (the career sum's source). */
    List<PlayerStatsDataValue> seasonsOfTeam(UUID teamId);

    /** The season's stats rows (the season recalc's upsert target). */
    List<PlayerStatsDataValue> seasonOfTeam(UUID teamId, UUID seasonId);

    /** The team's career rows. */
    List<CareerStatsDataValue> careersOfTeam(UUID teamId);

    /** The per-profile registration orders already allocated for the team. */
    Map<UUID, Long> registrationOrders(UUID teamId);

    void saveSeasonRow(PlayerStatsDataValue row);

    void saveCareerRow(CareerStatsDataValue row);
}
