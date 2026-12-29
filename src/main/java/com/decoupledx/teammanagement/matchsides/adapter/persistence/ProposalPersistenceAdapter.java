package com.decoupledx.teammanagement.matchsides.adapter.persistence;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalEvaluationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalGenerationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalInputsDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalPairDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRepository;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalRotationDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStateDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
class ProposalPersistenceAdapter implements ProposalRepository {

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    @Override
    public Optional<ProposalStateDataValue> find(UUID teamId, UUID matchId) {
        return jdbc.query("""
                SELECT p.*,
                       ARRAY(SELECT s.profile_id FROM assignment_sides s WHERE s.proposal_id = p.id AND s.side = 'A') AS a,
                       ARRAY(SELECT s.profile_id FROM assignment_sides s WHERE s.proposal_id = p.id AND s.side = 'B') AS b,
                       ARRAY(SELECT s.profile_id FROM assignment_sides s WHERE s.proposal_id = p.id AND s.side = 'BENCH') AS bench
                FROM assignment_proposals p
                WHERE p.team_id = :team AND p.match_id = :match
                """, Map.of("team", teamId, "match", matchId), (rs, _) -> state(rs)).stream().findFirst();
    }

    @Override
    public boolean lock(UUID teamId, UUID matchId, boolean write) {
        String query = "SELECT id FROM assignment_proposals WHERE team_id = :team AND match_id = :match";
        return !jdbc.queryForList(query + (write ? " FOR UPDATE" : " FOR SHARE"),
                Map.of("team", teamId, "match", matchId), UUID.class).isEmpty();
    }

    @Override
    public Optional<ProposalInputsDataValue> inputs(UUID matchId) {
        return jdbc.query("SELECT inputs FROM proposal_input_snapshots WHERE match_id = :match",
                Map.of("match", matchId), (rs, _) -> readInputs(rs)).stream().findFirst();
    }

    @Override
    public void insertInputs(ProposalInputsDataValue inputs) {
        jdbc.update("""
                INSERT INTO proposal_input_snapshots (match_id, team_id, cutoff_at, captured_at, inputs, origin)
                VALUES (:match, :team, :cutoff, :captured, CAST(:inputs AS jsonb), :origin)
                ON CONFLICT (match_id) DO NOTHING
                """, Map.of("match", inputs.matchId(), "team", inputs.teamId(), "cutoff", timestamp(inputs.cutoffAt()),
                "captured", timestamp(inputs.capturedAt().truncatedTo(ChronoUnit.MICROS)),
                "inputs", json.writeValueAsString(inputs), "origin", inputs.origin()));
    }

    private ProposalInputsDataValue readInputs(ResultSet rs) throws SQLException {
        return json.readValue(rs.getString("inputs"), ProposalInputsDataValue.class);
    }

    @Override
    public ProposalGenerationDataValue generation(ProposalStateDataValue state) {
        return jdbc.queryForObject("""
                SELECT evidence FROM proposal_generations WHERE proposal_id = :id AND generation = :generation
                """, generationKey(state), (rs, _) -> json.readValue(rs.getString(1), ProposalGenerationDataValue.class));
    }

    @Override
    public List<ProposalStrengthDataValue> strengths(ProposalStateDataValue state) {
        return jdbc.query("""
                SELECT snapshot FROM proposal_strengths WHERE proposal_id = :id AND generation = :generation
                ORDER BY profile_id
                """, generationKey(state), (rs, _) -> json.readValue(rs.getString(1), ProposalStrengthDataValue.class));
    }

    @Override
    public ProposalHistoryDataValue history(UUID teamId, List<UUID> profileIds) {
        return jdbc.query("""
                WITH relevant AS MATERIALIZED (
                    SELECT match_id, profile_id, side FROM assignment_history
                    WHERE team_id = :team AND profile_id IN (:ids) AND side IN ('A', 'B')
                )
                SELECT l.profile_id AS profile_id, r.profile_id AS peer, COUNT(*) AS together, 0 AS on_a, 0 AS on_b
                FROM relevant l JOIN relevant r
                    ON l.match_id = r.match_id AND l.side = r.side AND l.profile_id < r.profile_id
                GROUP BY l.profile_id, r.profile_id
                UNION ALL
                SELECT profile_id, NULL, 0, COUNT(*) FILTER (WHERE side = 'A'), COUNT(*) FILTER (WHERE side = 'B')
                FROM relevant GROUP BY profile_id
                ORDER BY profile_id, peer
                """, Map.of("team", teamId, "ids", profileIds), rs -> {
                    List<ProposalPairDataValue> pairs = new ArrayList<>();
                    List<ProposalRotationDataValue> rotation = new ArrayList<>();
                    while (rs.next()) {
                        UUID player = uuid(rs, "profile_id");
                        UUID peer = uuid(rs, "peer");
                        if (peer == null) {
                            rotation.add(new ProposalRotationDataValue(player, rs.getLong("on_a"), rs.getLong("on_b")));
                        } else {
                            pairs.add(new ProposalPairDataValue(player, peer, rs.getLong("together")));
                        }
                    }
                    return new ProposalHistoryDataValue(pairs, rotation);
                });
    }

    @Override
    public boolean insert(ProposalStateDataValue state) {
        return jdbc.update("""
                INSERT INTO assignment_proposals
                       (id, team_id, match_id, generation, state, evaluation, proposed_by, created_at, updated_at, version)
                VALUES (:id, :team, :match, :generation, 'DRAFT', CAST(:evaluation AS jsonb),
                        :proposedBy, :createdAt, :updatedAt, :version)
                ON CONFLICT (match_id) DO NOTHING
                """, stateParams(state)) == 1;
    }

    @Override
    public boolean update(ProposalStateDataValue state, long expectedVersion) {
        return jdbc.update("""
                UPDATE assignment_proposals
                SET generation = :generation, evaluation = CAST(:evaluation AS jsonb),
                    adjusted_by = :adjustedBy, adjusted_at = :adjustedAt, finalized_by = :finalizedBy,
                    finalized_at = :finalizedAt, updated_at = :updatedAt, version = :version, state = :state
                WHERE id = :id AND version = :expected AND state = 'DRAFT'
                """, stateParams(state).addValue("expected", expectedVersion)) == 1;
    }

    @Override
    public void insertGeneration(UUID proposalId, ProposalGenerationDataValue generation,
            List<ProposalStrengthDataValue> strengths) {
        jdbc.update("""
                INSERT INTO proposal_generations (proposal_id, generation, evidence)
                VALUES (:id, :generation, CAST(:evidence AS jsonb))
                """, Map.of("id", proposalId, "generation", generation.generation(), "evidence", json.writeValueAsString(generation)));
        var players = strengths.stream().map(p -> new MapSqlParameterSource()
                .addValue("id", proposalId).addValue("generation", generation.generation())
                .addValue("profile", p.profileId()).addValue("snapshot", json.writeValueAsString(p)))
                .toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate("""
                INSERT INTO proposal_strengths (proposal_id, generation, profile_id, snapshot)
                VALUES (:id, :generation, :profile, CAST(:snapshot AS jsonb))
                """, players);
    }

    @Override
    public void deleteGeneration(UUID proposalId, int generation) {
        jdbc.update("DELETE FROM proposal_generations WHERE proposal_id = :id AND generation = :generation",
                Map.of("id", proposalId, "generation", generation));
    }

    @Override
    public void replaceLineup(ProposalStateDataValue state, List<ProposalStrengthDataValue> strengths) {
        jdbc.update("DELETE FROM assignment_sides WHERE proposal_id = :id", Map.of("id", state.id()));
        jdbc.batchUpdate("""
                INSERT INTO assignment_sides (proposal_id, profile_id, side, full_name)
                VALUES (:id, :profile, :side, :name)
                """, assignments(state, strengths));
    }

    private static MapSqlParameterSource[] assignments(ProposalStateDataValue state, List<ProposalStrengthDataValue> strengths) {
        Map<UUID, String> sides = new HashMap<>();
        state.lineup().sideA().forEach(id -> sides.put(id, "A"));
        state.lineup().sideB().forEach(id -> sides.put(id, "B"));
        state.lineup().bench().forEach(id -> sides.put(id, "BENCH"));
        Map<UUID, ProposalStrengthDataValue> players = strengths.stream()
                .collect(Collectors.toMap(ProposalStrengthDataValue::profileId, Function.identity()));
        return sides.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(row -> new MapSqlParameterSource().addValue("id", state.id())
                        .addValue("profile", row.getKey()).addValue("side", row.getValue())
                        .addValue("name", players.get(row.getKey()).fullName()))
                .toArray(MapSqlParameterSource[]::new);
    }

    private MapSqlParameterSource stateParams(ProposalStateDataValue p) {
        return new MapSqlParameterSource()
                .addValue("id", p.id()).addValue("team", p.teamId()).addValue("match", p.matchId())
                .addValue("generation", p.generation()).addValue("version", p.version())
                .addValue("state", p.finalized() ? "FINALIZED" : "DRAFT")
                .addValue("evaluation", json.writeValueAsString(p.evaluation()))
                .addValue("proposedBy", p.proposedBy()).addValue("adjustedBy", p.adjustedBy())
                .addValue("finalizedBy", p.finalizedBy()).addValue("createdAt", timestamp(p.createdAt()))
                .addValue("updatedAt", timestamp(p.updatedAt())).addValue("adjustedAt", timestamp(p.adjustedAt()))
                .addValue("finalizedAt", timestamp(p.finalizedAt()));
    }

    private ProposalStateDataValue state(ResultSet rs) throws SQLException {
        var lineup = new ProposalLineupDataValue(ids(rs, "a"), ids(rs, "b"), ids(rs, "bench"));
        return new ProposalStateDataValue(uuid(rs, "id"), uuid(rs, "team_id"), uuid(rs, "match_id"),
                rs.getInt("generation"), rs.getLong("version"), uuid(rs, "proposed_by"), instant(rs, "created_at"),
                uuid(rs, "adjusted_by"), instant(rs, "adjusted_at"), uuid(rs, "finalized_by"), instant(rs, "finalized_at"),
                instant(rs, "updated_at"), lineup, json.readValue(rs.getString("evaluation"), ProposalEvaluationDataValue.class));
    }

    private static Map<String, ?> generationKey(ProposalStateDataValue state) {
        return Map.of("id", state.id(), "generation", state.generation());
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime timestamp = rs.getObject(column, OffsetDateTime.class);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private static List<UUID> ids(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        try {
            return Arrays.asList((UUID[]) array.getArray());
        } finally {
            array.free();
        }
    }
}
