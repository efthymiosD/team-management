package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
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
class MatchBallotFreezePersistenceAdapter implements MatchBallotFreezeRepository {

    private static final TypeReference<List<MatchParticipantDataValue>> ROSTER_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    @Override
    public List<UUID> due(Instant now, int limit) {
        return jdbc.sql("""
                SELECT id FROM matches
                WHERE confirmed_at < ballot_freeze_at AND ballot_freeze_at <= :now
                  AND ballot_freeze_completed_at IS NULL
                ORDER BY ballot_freeze_at, id LIMIT :limit
                """).param("now", now.atOffset(ZoneOffset.UTC)).param("limit", limit).query(UUID.class).list();
    }

    @Override
    public boolean insert(UUID matchId, Instant frozenAt, List<MatchParticipantDataValue> roster) {
        return jdbc.sql("""
                INSERT INTO match_ballot_freezes (match_id, frozen_at, roster)
                VALUES (:id, :at, CAST(:roster AS jsonb))
                ON CONFLICT (match_id) DO NOTHING
                """).param("id", matchId).param("at", frozenAt.atOffset(ZoneOffset.UTC))
                .param("roster", json.writeValueAsString(roster)).update() == 1;
    }

    @Override
    public void completeFreeze(UUID matchId, Instant now) {
        jdbc.sql("""
                UPDATE matches SET ballot_freeze_completed_at = :now WHERE id = :id AND ballot_freeze_completed_at IS NULL
                """).param("id", matchId).param("now", now.atOffset(ZoneOffset.UTC)).update();
    }

    @Override
    public Optional<MatchBallotFreezeDataValue> frozenRoster(UUID teamId, UUID matchId) {
        return jdbc.sql("""
                SELECT f.match_id, m.team_id, m.ballot_freeze_at, f.frozen_at, m.starts_at, m.required_team_size,
                       f.roster::text AS roster
                FROM match_ballot_freezes f JOIN matches m ON m.id = f.match_id
                WHERE f.match_id = :id AND m.team_id = :team
                """).param("id", matchId).param("team", teamId).query((rs, _) -> new MatchBallotFreezeDataValue(
                rs.getObject("match_id", UUID.class), rs.getObject("team_id", UUID.class),
                rs.getObject("ballot_freeze_at", OffsetDateTime.class).toInstant(),
                rs.getObject("frozen_at", OffsetDateTime.class).toInstant(),
                rs.getObject("starts_at", OffsetDateTime.class).toInstant(), rs.getInt("required_team_size"),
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
