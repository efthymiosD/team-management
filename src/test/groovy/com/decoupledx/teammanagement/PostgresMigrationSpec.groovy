package com.decoupledx.teammanagement

import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException

/**
 * Proves the migration convention (Flyway + flyway-database-postgresql) against
 * a real PostgreSQL instance and the schema's declared invariants — including
 * the Phase 3 match tables (BV-000).
 */
class PostgresMigrationSpec extends PostgresIntegrationSpec {

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "teams", "player_profiles", "accounts")
    }

    def "flyway applied the baseline schema successfully"() {
        expect:
        jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success = true",
                Integer.class) == 1
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'accounts'",
                Integer.class) == 1
    }

    def "accounts enforces unique idp subjects at the database level"() {
        when:
        jdbc.update("INSERT INTO accounts (account_id, idp_subject) VALUES (?, ?)",
                UUID.randomUUID(), "sub-duplicate")
        jdbc.update("INSERT INTO accounts (account_id, idp_subject) VALUES (?, ?)",
                UUID.randomUUID(), "sub-duplicate")
        then:
        thrown(DuplicateKeyException)
    }

    def "the phase-3 match tables exist"() {
        expect:
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = ?",
                Integer.class, table) == 1

        where:
        table << ["matches", "match_ballots", "match_participant_snapshots"]
    }

    def "matches enforces the team-size and confirmation-source checks at the database level"() {
        given:
        UUID teamId = insertTeam()
        UUID authorId = insertProfile()

        when: "the required team size is outside the predefined options {10, 12, 15, 18}"
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, required_team_size, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 11, ?, now())",
                UUID.randomUUID(), teamId, authorId)

        then:
        thrown(DataIntegrityViolationException)

        when: "the confirmation source is outside QUORUM/MANUAL"
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, required_team_size, confirmed_at, confirmation_source, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 10, now(), 'AUTO', ?, now())",
                UUID.randomUUID(), teamId, authorId)

        then:
        thrown(DataIntegrityViolationException)
    }

    def "match_ballots rejects a duplicate (match, profile) ballot"() {
        given:
        UUID matchId = insertMatch()
        UUID voterId = insertProfile()
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, now())",
                matchId, voterId)

        when:
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, now())",
                matchId, voterId)

        then:
        thrown(DuplicateKeyException)
    }

    def "match_participant_snapshots carries exactly one FK — to matches, never to player_profiles"() {
        expect: "the snapshot is denormalized: no FK to player_profiles (D-P03)"
        jdbc.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conrelid = 'match_participant_snapshots'::regclass "
                        + "AND contype = 'f' AND confrelid = 'matches'::regclass",
                Integer.class) == 1
    }

    private UUID insertTeam() {
        UUID id = UUID.randomUUID()
        jdbc.update("INSERT INTO teams (id, name, created_at, updated_at) VALUES (?, ?, now(), now())",
                id, "Migration Team")
        id
    }

    private UUID insertProfile() {
        UUID id = UUID.randomUUID()
        jdbc.update("INSERT INTO player_profiles (id, full_name, created_at, updated_at) VALUES (?, ?, now(), now())",
                id, "Migration Player")
        id
    }

    private UUID insertMatch() {
        UUID id = UUID.randomUUID()
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, required_team_size, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 10, ?, now())",
                id, insertTeam(), insertProfile())
        id
    }
}
