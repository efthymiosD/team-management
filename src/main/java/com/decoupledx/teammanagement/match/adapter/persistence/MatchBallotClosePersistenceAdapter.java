package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchRosterEntryDataValue;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
class MatchBallotClosePersistenceAdapter implements MatchBallotCloseRepository {

    private static final TypeReference<List<MatchRosterEntryDataValue>> ROSTER_TYPE =
            new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    @Override
    public List<UUID> dueCloses(Instant now, int limit) {
        return jdbc.sql("""
                SELECT id FROM matches
                WHERE ballot_state <> 'CLOSED' AND status IN ('DRAFT', 'CONFIRMED')
                  AND voting_closes_at <= :now
                ORDER BY voting_closes_at, id LIMIT :limit
                """).param("now", now.atOffset(ZoneOffset.UTC)).param("limit", limit)
                .query(UUID.class).list();
    }

    @Override
    public List<UUID> dueAutoCancels(Instant now, int limit) {
        return jdbc.sql("""
                SELECT id FROM matches
                WHERE status = 'DRAFT' AND starts_at <= :now
                ORDER BY starts_at, id LIMIT :limit
                """).param("now", now.atOffset(ZoneOffset.UTC)).param("limit", limit)
                .query(UUID.class).list();
    }

    @Override
    public void capture(UUID matchId, Instant closedAt, List<MatchRosterEntryDataValue> roster) {
        // Unconditional replace: the caller holds the match row lock and a
        // new close roster is the point (the fill-in flow may even share the
        // worker's close instant); event redelivery is deduped downstream.
        jdbc.sql("""
                INSERT INTO match_ballot_closes (match_id, closed_at, roster)
                VALUES (:id, :at, CAST(:roster AS jsonb))
                ON CONFLICT (match_id) DO UPDATE
                    SET closed_at = EXCLUDED.closed_at, roster = EXCLUDED.roster
                """).param("id", matchId).param("at", closedAt.atOffset(ZoneOffset.UTC))
                .param("roster", json.writeValueAsString(roster)).update();
    }

    @Override
    public Optional<MatchBallotCloseDataValue> closeRecord(UUID teamId, UUID matchId) {
        return jdbc.sql("""
                SELECT f.match_id, m.team_id, f.closed_at, m.starts_at, m.confirmed_size,
                       f.roster::text AS roster
                FROM match_ballot_closes f JOIN matches m ON m.id = f.match_id
                WHERE f.match_id = :id AND m.team_id = :team
                """).param("id", matchId).param("team", teamId)
                .query((rs, _) -> new MatchBallotCloseDataValue(
                        rs.getObject("match_id", UUID.class), rs.getObject("team_id", UUID.class),
                        rs.getObject("closed_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("starts_at", OffsetDateTime.class).toInstant(),
                        (Integer) rs.getObject("confirmed_size", Integer.class),
                        json.readValue(rs.getString("roster"), ROSTER_TYPE))).optional();
    }

    @Override
    public boolean proposalClosed(UUID matchId) {
        return jdbc.sql("SELECT first_result_at IS NOT NULL FROM matches WHERE id = :id")
                .param("id", matchId).query(Boolean.class).single();
    }

    @Override
    public void closeProposals(UUID matchId, Instant now) {
        jdbc.sql("""
                UPDATE matches SET first_result_at = :now WHERE id = :id AND first_result_at IS NULL
                """).param("id", matchId).param("now", now.atOffset(ZoneOffset.UTC)).update();
    }
}
