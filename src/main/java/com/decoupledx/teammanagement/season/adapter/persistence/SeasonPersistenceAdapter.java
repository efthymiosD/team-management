package com.decoupledx.teammanagement.season.adapter.persistence;

import com.decoupledx.teammanagement.season.domain.port.SeasonDataValue;
import com.decoupledx.teammanagement.season.domain.port.SeasonRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class SeasonPersistenceAdapter implements SeasonRepository {

    private static final RowMapper<SeasonDataValue> ROW = (rs, i) -> new SeasonDataValue(
            UUID.fromString(rs.getString("id")),
            UUID.fromString(rs.getString("team_id")),
            rs.getInt("sequence"),
            toInstant(rs, "started_at"),
            nullableInstant(rs, "ended_at"),
            nullableUuid(rs, "ended_by"));

    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Override
    public SeasonDataValue openByTeam(UUID teamId) {
        lazilyCreateFirstSeason(teamId);
        return openRow(teamId);
    }

    @Override
    public SeasonDataValue lockOpenByTeam(UUID teamId) {
        lazilyCreateFirstSeason(teamId);
        // If a concurrent end replaces the locked row, the first statement may see
        // neither the rechecked old row nor its successor in the original snapshot.
        Optional<SeasonDataValue> open;
        do {
            open = lockOpenExisting(teamId);
        } while (open.isEmpty());
        return open.orElseThrow();
    }

    @Override
    public Optional<SeasonDataValue> lockOpenExisting(UUID teamId) {
        List<SeasonDataValue> rows = jdbc.query(
                "SELECT id, team_id, sequence, started_at, ended_at, ended_by "
                        + "FROM seasons WHERE team_id = ? AND ended_at IS NULL FOR UPDATE",
                ROW, teamId);
        return rows.stream().findFirst();
    }

    @Override
    public void markEnded(UUID seasonId, UUID endedBy, Instant now) {
        jdbc.update("UPDATE seasons SET ended_at = ?, ended_by = ? "
                        + "WHERE id = ? AND ended_at IS NULL",
                Timestamp.from(now), endedBy, seasonId);
    }

    @Override
    public List<SeasonDataValue> seasonsOfTeam(UUID teamId) {
        return jdbc.query(
                "SELECT id, team_id, sequence, started_at, ended_at, ended_by "
                        + "FROM seasons WHERE team_id = ? ORDER BY sequence",
                ROW, teamId);
    }

    @Override
    public Optional<SeasonDataValue> find(UUID seasonId) {
        List<SeasonDataValue> rows = jdbc.query(
                "SELECT id, team_id, sequence, started_at, ended_at, ended_by "
                        + "FROM seasons WHERE id = ?", ROW, seasonId);
        return rows.stream().findFirst();
    }

    private void lazilyCreateFirstSeason(UUID teamId) {
        // Either season uniqueness index can win the race. Skip both conflicts without
        // aborting the transaction so the caller can see the winner in a fresh statement.
        jdbc.update("INSERT INTO seasons (id, team_id, sequence, started_at) "
                + "SELECT ?, ?, COALESCE((SELECT MAX(sequence) FROM seasons WHERE team_id = ?), 0) + 1, ? "
                + "WHERE NOT EXISTS (SELECT 1 FROM seasons WHERE team_id = ? AND ended_at IS NULL) "
                + "ON CONFLICT DO NOTHING",
                UUID.randomUUID(), teamId, teamId, Timestamp.from(clock.instant()), teamId);
    }

    private SeasonDataValue openRow(UUID teamId) {
        List<SeasonDataValue> rows = jdbc.query(
                "SELECT id, team_id, sequence, started_at, ended_at, ended_by "
                        + "FROM seasons WHERE team_id = ? AND ended_at IS NULL", ROW, teamId);
        return rows.getFirst();
    }

    private static Instant toInstant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static UUID nullableUuid(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
}
