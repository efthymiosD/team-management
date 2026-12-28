package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/// Persistence port for the season standings projection (`player_stats`):
/// recomputed from source inside the derivation (replace semantics, same-source
/// idempotence). `registrationOrder` is allocated once per (team, player)
/// and never reassigned. The career accumulator lives in player profile.
public interface StatsRepository {

    /// Serializes result projection rebuilds for this team until transaction completion.
    void lockTeamProjection(UUID teamId);

    /// Pins a published season/career projection while reading across module boundaries.
    void lockTeamProjectionForRead(UUID teamId);

    /// The season's stats rows (the season leaderboard's read model).
    List<PlayerStatsDataValue> seasonOfTeam(UUID teamId, UUID seasonId);

    /// The per-profile registration orders already allocated for the team.
    Map<UUID, Long> registrationOrders(UUID teamId);

    /// Adds previously unallocated orders while holding the team projection lock.
    void insertRegistrationOrders(UUID teamId, Map<UUID, Long> newOrders);

    List<HistoricalRegistrationDataValue> historicalRegistrations(UUID teamId);

    void seedHistoricalRegistrations(UUID teamId, List<HistoricalRegistrationDataValue> rows);

    /// Deletes the season's rows and inserts the recomputed set.
    void replaceSeasonRows(UUID teamId, UUID seasonId, List<PlayerStatsDataValue> rows);
}
