package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.domain.ResultSide;
import com.decoupledx.teammanagement.match.domain.port.ActualSideFrequencyDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.match.domain.port.PlayerSeasonResultsDataValue;
import com.decoupledx.teammanagement.match.domain.port.RecordedSideDataValue;
import com.decoupledx.teammanagement.match.domain.port.ResultPlayedTimeDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchResultPersistenceAdapter implements MatchResultRepository {

    private static final String APP_MATCH = "APP_MATCH";
    private static final String APP_MATCH_START_INSTANT = "APP_MATCH_START_INSTANT";
    private static final String UTC = "UTC";
    private static final String IMPORT_ORDINARY = "IMPORT_ORDINARY";
    private static final String SELECT = "SELECT r.id, r.match_id, r.team_id, r.season_id, "
            + "r.dataset_id, r.source_row, r.import_label, r.import_fingerprint, r.score_a, r.score_b, "
            + "r.created_by, r.updated_by, r.created_at, r.updated_at, r.version, r.guests_a, r.guests_b, "
            + "r.played_at, s.profile_id AS side_profile_id, "
            + "s.side AS side_name, s.full_name AS side_full_name "
            + "FROM match_results r LEFT JOIN result_sides s ON s.result_id = r.id ";
    private static final ResultSetExtractor<List<MatchResultDataValue>> RESULTS = rs -> {
        Map<UUID, MatchResultDataValue> byId = new LinkedHashMap<>();
        Map<UUID, List<RecordedSideDataValue>> sides = new LinkedHashMap<>();
        while (rs.next()) {
            UUID id = UUID.fromString(rs.getString("id"));
            MatchResultDataValue row = row(rs, id);
            byId.putIfAbsent(id, row);
            String sideProfileId = rs.getString("side_profile_id");
            if (sideProfileId != null) {
                sides.computeIfAbsent(id, _ -> new ArrayList<>())
                        .add(new RecordedSideDataValue(UUID.fromString(sideProfileId),
                                ResultSide.valueOf(rs.getString("side_name")),
                                rs.getString("side_full_name")));
            }
        }
        return byId.entrySet().stream()
                .map(entry -> entry.getValue().withSides(
                        sides.getOrDefault(entry.getKey(), List.of())))
                .toList();
    };

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    @Override
    public MatchResultDataValue saveAppResult(MatchResultDataValue result, Instant playedAt) {
        var time = new ResultPlayedTimeDataValue(null, UTC, APP_MATCH_START_INSTANT, Objects.requireNonNull(playedAt));
        try {
            insert(result, time, APP_MATCH);
        } catch (DataIntegrityViolationException failure) {
            // match_results_one_per_match — a second result for the same match.
            throw new BusinessException(ErrorCode.RESULT_ALREADY_RECORDED);
        }
        return result;
    }

    @Override
    public void saveImportedResult(MatchResultDataValue result, ResultPlayedTimeDataValue time) {
        try {
            insert(result, time, IMPORT_ORDINARY);
        } catch (DataIntegrityViolationException | ConcurrencyFailureException race) {
            // The imported-row races: match_results_import_kickoff_unique
            // (the D12 team-scoped kick-off identity backstop — the honest
            // 409 without a payload; the pre-commit D9/D12 warning carries
            // the listable duplicates), match_results_dataset_row_unique
            // and match_results_import_fingerprint_unique. The transaction
            // is dead either way (aborted-tx rule) — end the flow honestly.
            if (isKickoffUnique(race)) {
                throw new BusinessException(ErrorCode.IMPORT_KICKOFF_CONFLICT,
                        "A completed game in this batch was already imported");
            }
            throw new BusinessException(ErrorCode.IMPORT_GAME_DUPLICATE,
                    "A completed game in this batch was already imported");
        }
    }

    /// The failure message carries the violated constraint's name.
    private static boolean isKickoffUnique(RuntimeException race) {
        return String.valueOf(race.getMessage()).contains("match_results_import_kickoff_unique");
    }

    private void insert(MatchResultDataValue result, ResultPlayedTimeDataValue time, String format) {
        jdbc.update("""
                INSERT INTO match_results (id, match_id, team_id, season_id, dataset_id, source_row,
                    import_label, import_fingerprint, score_a, score_b, created_by, updated_by,
                    created_at, updated_at, version, played_at, played_source_local, played_zone,
                    played_time_policy, rating_format, rating_eligible, guests_a, guests_b)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, result.id(), result.matchId(), result.teamId(), result.seasonId(), result.datasetId(),
                result.sourceRow(), result.importLabel(), result.importFingerprint(),
                result.scoreA(), result.scoreB(),
                result.createdBy(), result.updatedBy(),
                Timestamp.from(result.createdAt()), Timestamp.from(result.updatedAt()), result.version(),
                time.instant() == null ? null : time.instant().atOffset(ZoneOffset.UTC), time.sourceLocal(),
                time.zone(), time.policy(), format, time.instant() != null, result.guestsA(), result.guestsB());
        insertSides(result.id(), result.sides());
    }

    @Override
    public Optional<MatchResultDataValue> findByMatch(UUID matchId) {
        return single(jdbc.query(SELECT + "WHERE r.match_id = ? "
                + "ORDER BY r.created_at, r.id, s.side, s.profile_id", RESULTS, matchId));
    }

    @Override
    public Optional<MatchResultDataValue> find(UUID resultId) {
        return single(jdbc.query(SELECT + "WHERE r.id = ? "
                + "ORDER BY s.side, s.profile_id", RESULTS, resultId));
    }

    @Override
    public List<MatchResultDataValue> findBySeason(UUID seasonId) {
        return jdbc.query(SELECT + "WHERE r.season_id = ? "
                + "ORDER BY r.created_at, r.id, s.side, s.profile_id", RESULTS, seasonId);
    }

    @Override
    public List<MatchResultDataValue> findByTeam(UUID teamId) {
        return jdbc.query(SELECT + "WHERE r.team_id = ? "
                + "ORDER BY r.created_at, r.id, s.side, s.profile_id", RESULTS, teamId);
    }

    @Override
    public List<ActualSideFrequencyDataValue> actualSideHistory(UUID teamId, List<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return List.of();
        }
        return namedJdbc.query("""
                WITH relevant AS MATERIALIZED (
                    SELECT s.result_id, s.profile_id, s.side
                    FROM match_results r JOIN result_sides s ON s.result_id = r.id
                    WHERE r.team_id = :team AND s.profile_id IN (:ids)
                )
                SELECT l.profile_id, r.profile_id AS peer, COUNT(*) AS together, 0 AS on_a, 0 AS on_b
                FROM relevant l JOIN relevant r
                    ON l.result_id = r.result_id AND l.side = r.side AND l.profile_id < r.profile_id
                GROUP BY l.profile_id, r.profile_id
                UNION ALL
                SELECT profile_id, NULL, 0, COUNT(*) FILTER (WHERE side = 'A'), COUNT(*) FILTER (WHERE side = 'B')
                FROM relevant GROUP BY profile_id
                ORDER BY profile_id, peer
                """, Map.of("team", teamId, "ids", profileIds),
                (rs, _) -> new ActualSideFrequencyDataValue(rs.getObject("profile_id", UUID.class),
                        rs.getObject("peer", UUID.class), rs.getLong("together"), rs.getLong("on_a"), rs.getLong("on_b")));
    }

    @Override
    public List<PlayerSeasonResultsDataValue> countPlayerResultsBySeason(UUID teamId, UUID profileId) {
        return jdbc.query("""
                SELECT r.season_id, COUNT(*) AS played,
                       COUNT(*) FILTER (WHERE (s.side = ? AND r.score_a > r.score_b)
                                            OR (s.side = ? AND r.score_b > r.score_a)) AS wins,
                       COUNT(*) FILTER (WHERE r.score_a = r.score_b) AS draws
                FROM match_results r
                JOIN result_sides s ON s.result_id = r.id AND s.profile_id = ?
                WHERE r.team_id = ?
                GROUP BY r.season_id
                """, (rs, _) -> new PlayerSeasonResultsDataValue(rs.getObject("season_id", UUID.class),
                rs.getLong("played"), rs.getLong("wins"), rs.getLong("draws")),
                ResultSide.A.name(), ResultSide.B.name(), profileId, teamId);
    }

    @Override
    public Map<UUID, MatchResultDataValue> findByMatchIds(Collection<UUID> matchIds) {
        if (matchIds.isEmpty()) {
            return Map.of();
        }
        List<MatchResultDataValue> rows = jdbc.query(SELECT + "WHERE r.match_id IN ("
                + String.join(",", java.util.Collections.nCopies(matchIds.size(), "?"))
                + ") ORDER BY r.created_at, r.id, s.side, s.profile_id",
                RESULTS, matchIds.toArray());
        Map<UUID, MatchResultDataValue> byMatch = new LinkedHashMap<>();
        for (MatchResultDataValue row : rows) {
            if (row.matchId() != null) {
                byMatch.put(row.matchId(), row);
            }
        }
        return byMatch;
    }

    @Override
    public MatchResultDataValue editScores(UUID resultId, int scoreA, int scoreB, UUID editedBy,
            Instant editedAt, long expectedVersion) {
        int updated = jdbc.update("UPDATE match_results SET score_a = ?, score_b = ?, "
                        + "updated_by = ?, updated_at = ?, version = version + 1 "
                        + "WHERE id = ? AND version = ?",
                scoreA, scoreB, editedBy, Timestamp.from(editedAt), resultId, expectedVersion);
        if (updated == 0) {
            return null;
        }
        return find(resultId).orElseThrow();
    }

    @Override
    public void delete(UUID resultId) {
        jdbc.update("DELETE FROM match_results WHERE id = ?", resultId);
    }

    @Override
    public boolean replaceImported(UUID resultId, MatchResultDataValue content,
            ResultPlayedTimeDataValue time) {
        int updated = jdbc.update("""
                UPDATE match_results SET import_label = ?, import_fingerprint = ?,
                    score_a = ?, score_b = ?, guests_a = ?, guests_b = ?,
                    played_at = ?, played_source_local = ?, played_zone = ?, played_time_policy = ?,
                    updated_by = ?, updated_at = ?, version = version + 1
                WHERE id = ? AND dataset_id IS NOT NULL
                """, content.importLabel(), content.importFingerprint(),
                content.scoreA(), content.scoreB(), content.guestsA(), content.guestsB(),
                time.instant() == null ? null : time.instant().atOffset(ZoneOffset.UTC),
                time.sourceLocal(), time.zone(), time.policy(),
                content.updatedBy(), Timestamp.from(content.updatedAt()), resultId);
        if (updated == 0) {
            return false;
        }
        jdbc.update("DELETE FROM result_sides WHERE result_id = ?", resultId);
        insertSides(resultId, content.sides());
        return true;
    }

    private static MatchResultDataValue row(ResultSet rs, UUID id) throws SQLException {
        return new MatchResultDataValue(id,
                nullableUuid(rs, "match_id"),
                UUID.fromString(rs.getString("team_id")),
                UUID.fromString(rs.getString("season_id")),
                rs.getString("dataset_id"),
                (Integer) rs.getObject("source_row"),
                rs.getString("import_label"),
                rs.getString("import_fingerprint"),
                List.of(),
                rs.getInt("score_a"),
                rs.getInt("score_b"),
                UUID.fromString(rs.getString("created_by")),
                UUID.fromString(rs.getString("updated_by")),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant(),
                 rs.getLong("version"),
                 rs.getInt("guests_a"),
                 rs.getInt("guests_b"),
                 nullableInstant(rs, "played_at"));
    }

    private static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        Timestamp playedAt = rs.getTimestamp(column);
        return playedAt == null ? null : playedAt.toInstant();
    }

    private static Optional<MatchResultDataValue> single(List<MatchResultDataValue> rows) {
        return rows.stream().findFirst();
    }

    private void insertSides(UUID resultId, List<RecordedSideDataValue> sides) {
        jdbc.batchUpdate("INSERT INTO result_sides (result_id, profile_id, side, full_name) "
                        + "VALUES (?, ?, ?, ?)",
                sides, sides.size(),
                (PreparedStatement ps, RecordedSideDataValue side) -> {
                    ps.setObject(1, resultId);
                    ps.setObject(2, side.profileId());
                    ps.setString(3, side.side().name());
                    ps.setString(4, side.fullName());
                });
    }

    private static UUID nullableUuid(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
}
