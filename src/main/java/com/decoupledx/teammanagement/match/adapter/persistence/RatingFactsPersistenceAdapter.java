package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.RatingFactDataValue;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
class RatingFactsPersistenceAdapter implements RatingFactsRepository {

    private static final String PAGE = """
            WITH page AS (
                SELECT id, played_at, rating_source_key, rating_format, rating_eligible,
                       score_a, score_b, guests_a, guests_b
                FROM match_results
                WHERE played_at IS NOT NULL %s
                ORDER BY played_at, rating_source_key LIMIT ?
            )
            SELECT page.*, sides.a, sides.b
            FROM page CROSS JOIN LATERAL (
                SELECT array_agg(profile_id ORDER BY profile_id) FILTER (WHERE side = 'A') AS a,
                       array_agg(profile_id ORDER BY profile_id) FILTER (WHERE side = 'B') AS b
                FROM result_sides WHERE result_id = page.id
            ) sides
            ORDER BY played_at, rating_source_key
            """;

    private final JdbcTemplate jdbc;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long lockRevision() {
        return jdbc.queryForObject("""
                SELECT revision FROM match_result_rating_revision WHERE singleton FOR UPDATE
                """, Long.class);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void advanceRevision() {
        jdbc.update("UPDATE match_result_rating_revision SET revision = revision + 1 WHERE singleton");
    }

    @Override
    public List<RatingFactDataValue> pageAfter(Instant playedAt, String sourceKey, int limit) {
        return playedAt == null
                ? jdbc.query(PAGE.formatted(""), (rs, _) -> fact(rs), limit)
                : jdbc.query(PAGE.formatted("AND (played_at, rating_source_key) > (?, ?)"),
                        (rs, _) -> fact(rs), playedAt.atOffset(ZoneOffset.UTC), sourceKey, limit);
    }

    @Override
    public long unresolvedPlayedTimes() {
        return jdbc.queryForObject("SELECT count(*) FROM match_results WHERE played_at IS NULL", Long.class);
    }

    private static RatingFactDataValue fact(ResultSet rs) throws SQLException {
        return new RatingFactDataValue(rs.getString("rating_source_key"),
                rs.getObject("played_at", OffsetDateTime.class).toInstant(),
                rs.getString("rating_format"), rs.getBoolean("rating_eligible"),
                rs.getInt("score_a"), rs.getInt("score_b"), profiles(rs, "a"), profiles(rs, "b"),
                rs.getInt("guests_a"), rs.getInt("guests_b"));
    }

    private static List<UUID> profiles(ResultSet rs, String column) throws SQLException {
        Array ids = rs.getArray(column);
        if (ids == null) {
            return List.of();
        }
        try {
            return Arrays.asList((UUID[]) ids.getArray());
        } finally {
            ids.free();
        }
    }
}
