package com.decoupledx.teammanagement.ranking.adapter.persistence;

import com.decoupledx.teammanagement.ranking.domain.port.ImportBatchRepository;
import com.decoupledx.teammanagement.ranking.domain.port.ImportedKickoffDataValue;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class ImportBatchPersistenceAdapter implements ImportBatchRepository {

    private final JdbcTemplate jdbc;

    @Override
    public UUID record(UUID teamId, String batchRef, String batchHash, int gameCount) {
        UUID batchId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO import_batches (id, team_id, batch_hash, batch_ref, game_count)
                VALUES (?, ?, ?, ?, ?)
                """, batchId, teamId, batchHash, batchRef, gameCount);
        return batchId;
    }

    @Override
    public List<ImportedKickoffDataValue> existingByKickOffs(UUID teamId,
            Collection<Instant> kickOffs) {
        if (kickOffs.isEmpty()) {
            return List.of();
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(kickOffs.size(), "?"));
        Object[] params = new Object[1 + kickOffs.size()];
        params[0] = teamId;
        int index = 1;
        for (Instant kickOff : kickOffs) {
            // Timestamp params (NOT OffsetDateTime): pgjdbc binary mode sends
            // the Timestamp's JVM-zone wall time for timestamptz, the same
            // round trip the read path uses — the absolute instants compare.
            params[index++] = Timestamp.from(kickOff);
        }
        // queryForList (NOT a row-callback lambda): the callback overload is
        // ambiguous under lambda coercion and can silently yield nothing.
        List<Map<String, Object>> found = jdbc.queryForList("""
                SELECT id, played_at, import_label, score_a, score_b, season_id,
                       (match_id IS NOT NULL) AS app_match
                FROM match_results
                WHERE team_id = ? AND played_at IN (%s)
                """.formatted(placeholders), params);
        Map<UUID, ImportedKickoffDataValue> byId = new LinkedHashMap<>();
        for (Map<String, Object> foundRow : found) {
            UUID id = (UUID) foundRow.get("id");
            byId.put(id, new ImportedKickoffDataValue(
                    id,
                    ((Timestamp) foundRow.get("played_at")).toInstant(),
                    (String) foundRow.get("import_label"),
                    (Integer) foundRow.get("score_a"), (Integer) foundRow.get("score_b"),
                    (Boolean) foundRow.get("app_match"),
                    (UUID) foundRow.get("season_id"),
                    Map.of()));
        }
        // The sides resolve in ONE extra batched read (bounded by the hit rows).
        Map<UUID, Map<String, UUID>> sides = new LinkedHashMap<>();
        if (!byId.isEmpty()) {
            jdbc.queryForList("""
                    SELECT s.result_id, s.profile_id, s.full_name
                    FROM result_sides s
                    WHERE s.result_id IN (%s)
                    """.formatted(String.join(",", java.util.Collections.nCopies(byId.size(), "?"))),
                    byId.keySet().toArray()).forEach(sideRow -> {
                UUID resultId = (UUID) sideRow.get("result_id");
                sides.computeIfAbsent(resultId, _ -> new LinkedHashMap<>())
                        .put((String) sideRow.get("full_name"), (UUID) sideRow.get("profile_id"));
            });
        }
        return byId.values().stream()
                .map(row -> new ImportedKickoffDataValue(row.resultId(), row.kickOff(),
                        row.label(), row.scoreA(), row.scoreB(), row.appMatch(),
                        row.seasonId(), sides.getOrDefault(row.resultId(), Map.of())))
                .toList();
    }
}
