package com.decoupledx.teammanagement

import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException

/**
 * Proves the migration convention (Flyway + flyway-database-postgresql) against
 * a real PostgreSQL instance and the schema's declared invariants — including
 * the match tables.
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

    // --- ranking schemas ----------------------------------------------------------------------

    def "the ranking tables exist"() {
        expect:
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = ?",
                Integer.class, table) == 1

        where:
        table << ["seasons", "player_ratings", "player_stats", "career_stats", "match_results",
                  "result_sides", "assignment_proposals", "assignment_sides", "proposal_input_snapshots",
                    "proposal_strengths", "proposal_generations", "assignment_history", "season_ranking_rows",
                   "season_ranking_archives", "player_registration_orders"]
    }

    def "matches carries the REQUIRED duration column"() {
        expect:
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns WHERE table_name = 'matches' "
                        + "AND column_name = 'duration_minutes' AND is_nullable = 'NO'",
                Integer.class) == 1
    }

    def "the retired removal-reopen residue is gone from the schema"() {
        expect: "no reopen_until column"
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns WHERE table_name = 'matches' "
                        + "AND column_name = 'reopen_until'", Integer.class) == 0
        and: "no matches_reopen_due index"
        jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'matches_reopen_due'",
                Integer.class) == 0
    }

    def "the preferred positions live in the ordered child table with the role CHECK"() {
        given: "a profile"
        def teamId = insertTeam()
        def profileId = insertProfile()

        when: "an ordered multi-selection is stored (primary first)"
        jdbc.update("INSERT INTO player_preferred_positions (profile_id, position, sort_order) "
                + "VALUES (?, 'DEFENDER', 1), (?, 'GK', 2)", profileId, profileId)
        then:
        jdbc.queryForList("SELECT position FROM player_preferred_positions "
                + "WHERE profile_id = ? ORDER BY sort_order", String.class, profileId)
                == ["DEFENDER", "GK"]

        when: "an unknown role is rejected"
        jdbc.update("INSERT INTO player_preferred_positions (profile_id, position, sort_order) "
                + "VALUES (?, 'GOALIE', 1)", profileId)
        then:
        thrown(DataIntegrityViolationException)

        when: "a duplicate role for the profile is rejected by the PK"
        jdbc.update("INSERT INTO player_preferred_positions (profile_id, position, sort_order) "
                + "VALUES (?, 'GK', 1)", profileId)
        then:
        thrown(DuplicateKeyException)
    }

    def "the position child table references its profile inside the playerprofile module"() {
        expect: "exactly ONE FK — to player_profiles (intra-module)"
        jdbc.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conrelid = 'player_preferred_positions'::regclass "
                        + "AND contype = 'f' AND confrelid = 'player_profiles'::regclass",
                Integer.class) == 1
        and: "the profiles row carries NO position column anymore"
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns WHERE table_name = 'player_profiles' "
                        + "AND column_name = 'preferred_position'", Integer.class) == 0
    }

    def "one open season per team is enforced by the partial-unique index"() {
        given:
        def teamId = insertTeam()
        jdbc.update("INSERT INTO seasons (id, team_id, sequence) VALUES (?, ?, 1)",
                UUID.randomUUID(), teamId)

        when: "a SECOND OPEN season for the same team"
        jdbc.update("INSERT INTO seasons (id, team_id, sequence) VALUES (?, ?, 2)",
                UUID.randomUUID(), teamId)
        then:
        thrown(DuplicateKeyException)

        when: "a CLOSED season coexists with the open one (sequence differs)"
        jdbc.update("INSERT INTO seasons (id, team_id, sequence, ended_at, ended_by) "
                + "VALUES (?, ?, 2, now(), ?)",
                UUID.randomUUID(), teamId, insertProfile())
        then:
        jdbc.queryForObject("SELECT count(*) FROM seasons WHERE team_id = ?",
                Integer.class, teamId) == 2
    }

    def "match_results enforces exactly one identity per row"() {
        given:
        def teamId = insertTeam()
        def seasonId = insertSeason(teamId)
        def authorId = insertProfile()
        def matchId = insertMatch()

        when: "an app result (match identity, no dataset identity)"
        jdbc.update("INSERT INTO match_results (id, match_id, team_id, score_a, score_b, "
                + "season_id, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, 3, 2, ?, ?, ?, now(), now())",
                UUID.randomUUID(), matchId, teamId, seasonId, authorId, authorId)
        then:
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 1

        when: "a SECOND app result for the same match (partial-unique one-per-match)"
        jdbc.update("INSERT INTO match_results (id, match_id, team_id, score_a, score_b, "
                + "season_id, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, 1, 1, ?, ?, ?, now(), now())",
                UUID.randomUUID(), matchId, teamId, seasonId, authorId, authorId)
        then:
        thrown(DuplicateKeyException)

        when: "an imported result carrying BOTH identities is rejected"
        jdbc.update("INSERT INTO match_results (id, match_id, team_id, score_a, score_b, "
                + "season_id, dataset_id, source_row, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, ?, 1, 0, ?, 'legacy-2025', 4, ?, ?, now(), now())",
                UUID.randomUUID(), matchId, teamId, seasonId, authorId, authorId)
        then:
        thrown(DataIntegrityViolationException)

        when: "a dataset result (no match identity) is accepted"
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, "
                + "dataset_id, source_row, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, 2, 2, ?, 'legacy-2025', 4, ?, ?, now(), now())",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId)
        then:
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 2

        when: "a duplicate dataset (id, row) is rejected"
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, "
                + "dataset_id, source_row, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, 0, 0, ?, 'legacy-2025', 4, ?, ?, now(), now())",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId)
        then:
        thrown(DuplicateKeyException)
    }

    def "negative scores are rejected by the score CHECK"() {
        given:
        def teamId = insertTeam()
        def seasonId = insertSeason(teamId)
        def authorId = insertProfile()

        when:
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, "
                + "dataset_id, source_row, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, -1, 0, ?, 'legacy-x', 1, ?, ?, now(), now())",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId)
        then:
        thrown(DataIntegrityViolationException)
    }

    def "the match tables exist"() {
        expect:
        jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = ?",
                Integer.class, table) == 1

        where:
        table << ["matches", "match_ballots", "match_participant_snapshots", "match_ballot_closes"]
    }

    def "matches enforces the status, ballot-state and confirmation-source checks at the database level"() {
        given:
        UUID teamId = insertTeam()
        UUID authorId = insertProfile()

        when: "the lifecycle status is outside the state machine"
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, status, duration_minutes, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 'PAUSED', 90, ?, now())",
                UUID.randomUUID(), teamId, authorId)

        then:
        thrown(DataIntegrityViolationException)

        when: "the ballot state is outside the state machine"
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, ballot_state, duration_minutes, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 'FROZEN', 90, ?, now())",
                UUID.randomUUID(), teamId, authorId)

        then:
        thrown(DataIntegrityViolationException)

        when: "the confirmation source is outside AUTO/MANUAL"
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, confirmed_size, duration_minutes, confirmed_at, confirmation_source, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 10, 90, now(), 'QUORUM', ?, now())",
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
        expect: "the snapshot is denormalized: no FK to player_profiles"
        jdbc.queryForObject(
                "SELECT count(*) FROM pg_constraint WHERE conrelid = 'match_participant_snapshots'::regclass "
                        + "AND contype = 'f' AND confrelid = 'matches'::regclass",
                Integer.class) == 1
    }

    private UUID insertTeam() {
        UUID id = UUID.randomUUID()
        jdbc.update("INSERT INTO teams (id, name, created_at, updated_at) VALUES (?, ?, now(), now())",
                id, "Migration Team " + id)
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
        jdbc.update("INSERT INTO matches (id, team_id, starts_at, voting_closes_at, duration_minutes, created_by, created_at) "
                + "VALUES (?, ?, now(), now(), 90, ?, now())",
                id, insertTeam(), insertProfile())
        id
    }

    private UUID insertSeason(UUID teamId) {
        UUID id = UUID.randomUUID()
        jdbc.update("INSERT INTO seasons (id, team_id, sequence) VALUES (?, ?, 1)", id, teamId)
        id
    }
}
