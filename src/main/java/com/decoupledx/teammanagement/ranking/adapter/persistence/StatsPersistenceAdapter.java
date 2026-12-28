package com.decoupledx.teammanagement.ranking.adapter.persistence;

import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import java.sql.PreparedStatement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class StatsPersistenceAdapter implements StatsRepository {

    private static final String TEAM_LOCK_PREFIX = "ranking:result-projection:";

    private static final RowMapper<PlayerStatsDataValue> SEASON_ROW = (rs, i) ->
            new PlayerStatsDataValue(
                    UUID.fromString(rs.getString("team_id")),
                    UUID.fromString(rs.getString("season_id")),
                    UUID.fromString(rs.getString("profile_id")),
                    rs.getString("full_name"),
                    rs.getInt("games"),
                    rs.getInt("wins"),
                    rs.getInt("draws"),
                    rs.getInt("losses"),
                    rs.getInt("points"),
                    rs.getLong("registration_order"),
                    rs.getLong("version"));

    private final JdbcTemplate jdbc;

    @Override
    public void lockTeamProjection(UUID teamId) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                TEAM_LOCK_PREFIX + teamId);
    }

    @Override
    public void lockTeamProjectionForRead(UUID teamId) {
        jdbc.query("SELECT pg_advisory_xact_lock_shared(hashtextextended(?, 0))", rs -> null,
                TEAM_LOCK_PREFIX + teamId);
    }

    @Override
    public List<PlayerStatsDataValue> seasonOfTeam(UUID teamId, UUID seasonId) {
        return jdbc.query("SELECT * FROM player_stats WHERE team_id = ? AND season_id = ? "
                + "ORDER BY registration_order", SEASON_ROW, teamId, seasonId);
    }

    @Override
    public Map<UUID, Long> registrationOrders(UUID teamId) {
        Map<UUID, Long> orders = new HashMap<>();
        jdbc.query("SELECT profile_id, registration_order FROM player_registration_orders WHERE team_id = ?",
                rs -> {
                    orders.put(rs.getObject("profile_id", UUID.class), rs.getLong("registration_order"));
                }, teamId);
        return orders;
    }

    @Override
    public void insertRegistrationOrders(UUID teamId, Map<UUID, Long> newOrders) {
        if (!newOrders.isEmpty()) {
            jdbc.batchUpdate("""
                    INSERT INTO player_registration_orders (team_id, profile_id, registration_order)
                    VALUES (?, ?, ?)
                    """, newOrders.entrySet(), 500, (ps, entry) -> {
                ps.setObject(1, teamId);
                ps.setObject(2, entry.getKey());
                ps.setLong(3, entry.getValue());
            });
        }
    }

    @Override
    public List<HistoricalRegistrationDataValue> historicalRegistrations(UUID teamId) {
        return jdbc.query("""
                SELECT profile_id, registration_order, historical_season_id, historical_name
                FROM player_registration_orders WHERE team_id = ? AND historical_season_id IS NOT NULL
                """, (rs, _) -> new HistoricalRegistrationDataValue(rs.getObject("historical_season_id", UUID.class),
                rs.getObject("profile_id", UUID.class), rs.getLong("registration_order"),
                rs.getString("historical_name")), teamId);
    }

    @Override
    public void seedHistoricalRegistrations(UUID teamId, List<HistoricalRegistrationDataValue> rows) {
        jdbc.batchUpdate("""
                INSERT INTO player_registration_orders (team_id, profile_id, registration_order,
                    historical_season_id, historical_name) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (team_id, profile_id) DO UPDATE SET historical_season_id = EXCLUDED.historical_season_id,
                    historical_name = EXCLUDED.historical_name
                """, rows, 128, (ps, row) -> {
            ps.setObject(1, teamId);
            ps.setObject(2, row.profileId());
            ps.setLong(3, row.order());
            ps.setObject(4, row.seasonId());
            ps.setString(5, row.fullName());
        });
    }

    @Override
    public void replaceSeasonRows(UUID teamId, UUID seasonId, List<PlayerStatsDataValue> rows) {
        jdbc.update("DELETE FROM player_stats WHERE team_id = ? AND season_id = ?", teamId, seasonId);
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("INSERT INTO player_stats (team_id, season_id, profile_id, games, "
                        + "wins, draws, losses, points, full_name, registration_order, version) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                rows, 500,
                (PreparedStatement ps, PlayerStatsDataValue row) -> {
                    ps.setObject(1, row.teamId());
                    ps.setObject(2, row.seasonId());
                    ps.setObject(3, row.profileId());
                    ps.setInt(4, row.games());
                    ps.setInt(5, row.wins());
                    ps.setInt(6, row.draws());
                    ps.setInt(7, row.losses());
                    ps.setInt(8, row.points());
                    ps.setString(9, row.fullName());
                    ps.setLong(10, row.registrationOrder());
                    ps.setLong(11, row.version());
                });
    }
}
