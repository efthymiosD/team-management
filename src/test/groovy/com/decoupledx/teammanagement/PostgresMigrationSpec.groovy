package com.decoupledx.teammanagement

import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.sql.Timestamp
import java.time.Instant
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

    // --- FEAT-003 import schema ------------------------------------------------

    def "the import batches table is the per-team audit record (no identity uniqueness)"() {
        given: "the table exists"
        expect:
        jdbc.queryForObject("SELECT count(*) FROM information_schema.tables "
                + "WHERE table_name = 'import_batches'", Integer.class) == 1
        and: "plan v2 retired the hash/ref identity — duplicate content re-submissions are legitimate audit rows"
        def teamId = insertTeam()
        jdbc.update("INSERT INTO import_batches (id, team_id, batch_hash, batch_ref, game_count) "
                + "VALUES (?, ?, 'hash-1', 'ref-1', 2)", UUID.randomUUID(), teamId)
        jdbc.update("INSERT INTO import_batches (id, team_id, batch_hash, batch_ref, game_count) "
                + "VALUES (?, ?, 'hash-1', 'ref-1', 2)", UUID.randomUUID(), teamId)
        jdbc.queryForObject("SELECT count(*) FROM import_batches WHERE team_id = ?",
                Integer.class, teamId) == 2

        when: "a zero game count"
        jdbc.update("INSERT INTO import_batches (id, team_id, batch_hash, game_count) "
                + "VALUES (?, ?, 'hash-3', 0)", UUID.randomUUID(), teamId)
        then:
        thrown(DataIntegrityViolationException)
    }

    def "match_results carries the import label and the cross-batch fingerprint guard"() {
        expect: "the widened result-path columns"
        jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_name = 'match_results' "
                + "AND column_name IN ('import_label', 'import_fingerprint')", Integer.class) == 2
        and: "the partial-unique fingerprint index exists"
        jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = "
                + "'match_results_import_fingerprint_unique'", Integer.class) == 1
        and: "a repeated fingerprint for the team is rejected"
        def teamId = insertTeam()
        def seasonId = insertSeason(teamId)
        def authorId = insertProfile()
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, dataset_id, "
                + "source_row, import_label, import_fingerprint, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, 1, 0, ?, 'batch', 1, 'MD 1', 'fp-1', ?, ?, now(), now())",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId)

        when:
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, dataset_id, "
                + "source_row, import_label, import_fingerprint, created_by, updated_by, created_at, updated_at) "
                + "VALUES (?, ?, 1, 0, ?, 'batch', 2, 'MD 1', 'fp-1', ?, ?, now(), now())",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId)
        then:
        thrown(DuplicateKeyException)
    }

    def "the retired legacy-import ledger is gone from the schema"() {
        expect: "no legacy_imports table"
        jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name = 'legacy_imports'",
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

    def "the team-scoped kick-off instant is unique among imported rows (owner amendment)"() {
        given: "the partial-unique kickoff index exists"
        jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = "
                + "'match_results_import_kickoff_unique'", Integer.class) == 1
        def teamId = insertTeam()
        def seasonId = insertSeason(teamId)
        def authorId = insertProfile()
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, "
                + "dataset_id, source_row, created_by, updated_by, created_at, updated_at, played_at) "
                + "VALUES (?, ?, 1, 0, ?, 'batch', 1, ?, ?, now(), now(), ?)",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId,
                java.time.OffsetDateTime.ofInstant(Instant.parse("2026-03-01T17:00:00Z"), java.time.ZoneOffset.UTC))

        when: "a SECOND imported row with the same (team, kick-off instant)"
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, "
                + "dataset_id, source_row, created_by, updated_by, created_at, updated_at, played_at) "
                + "VALUES (?, ?, 0, 2, ?, 'other', 1, ?, ?, now(), now(), ?)",
                UUID.randomUUID(), teamId, seasonId, authorId, authorId,
                java.time.OffsetDateTime.ofInstant(Instant.parse("2026-03-01T17:00:00Z"), java.time.ZoneOffset.UTC))
        then:
        thrown(DuplicateKeyException)

        when: "the same instant on ANOTHER team is fine (team-scoped identity)"
        def otherTeam = insertTeam()
        def otherSeason = insertSeason(otherTeam)
        jdbc.update("INSERT INTO match_results (id, team_id, score_a, score_b, season_id, "
                + "dataset_id, source_row, created_by, updated_by, created_at, updated_at, played_at) "
                + "VALUES (?, ?, 1, 0, ?, 'batch-other', 1, ?, ?, now(), now(), ?)",
                UUID.randomUUID(), otherTeam, otherSeason, authorId, authorId,
                java.time.OffsetDateTime.ofInstant(Instant.parse("2026-03-01T17:00:00Z"), java.time.ZoneOffset.UTC))
        then:
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE played_at = ?",
                Integer.class, java.time.OffsetDateTime.ofInstant(Instant.parse("2026-03-01T17:00:00Z"), java.time.ZoneOffset.UTC)) == 2

        when: "an APP row (match_id set) is EXEMPT — the partial index excludes it"
        def matchId = insertMatch()
        jdbc.update("INSERT INTO match_results (id, match_id, team_id, score_a, score_b, "
                + "season_id, created_by, updated_by, created_at, updated_at, played_at) "
                + "VALUES (?, ?, ?, 2, 1, ?, ?, ?, now(), now(), ?)",
                UUID.randomUUID(), matchId, teamId, seasonId, authorId, authorId,
                java.time.OffsetDateTime.ofInstant(Instant.parse("2026-03-01T17:00:00Z"), java.time.ZoneOffset.UTC))
        then:
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE team_id = ? AND match_id IS NOT NULL",
                Integer.class, teamId) == 1
    }

    def "player phones are canonical and unique app-wide (REQ-15, decision D7)"() {
        given: "the partial-unique phone index exists and the CHECK enforces the canonical shape"
        jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE indexname = "
                + "'player_profiles_phone_unique'", Integer.class) == 1
        def now = Timestamp.from(Instant.now())

        when: "a spaced phone violates the CHECK"
        jdbc.update("INSERT INTO player_profiles (id, full_name, phone, created_at, updated_at) "
                + "VALUES (?, 'Spaced', '+48 600 000 000', ?, ?)", UUID.randomUUID(), now, now)
        then:
        thrown(DataIntegrityViolationException)

        when: "two profiles share one canonical phone"
        jdbc.update("INSERT INTO player_profiles (id, full_name, phone, created_at, updated_at) "
                + "VALUES (?, 'First', '+48600000000', ?, ?)", UUID.randomUUID(), now, now)
        jdbc.update("INSERT INTO player_profiles (id, full_name, phone, created_at, updated_at) "
                + "VALUES (?, 'Second', '+48600000000', ?, ?)", UUID.randomUUID(), now, now)
        then:
        thrown(DuplicateKeyException)

        expect: "historical profiles (phone NULL) coexist freely"
        jdbc.update("INSERT INTO player_profiles (id, full_name, created_at, updated_at) "
                + "VALUES (?, 'Historical A', ?, ?)", UUID.randomUUID(), now, now) == 1
        jdbc.update("INSERT INTO player_profiles (id, full_name, created_at, updated_at) "
                + "VALUES (?, 'Historical B', ?, ?)", UUID.randomUUID(), now, now) == 1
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
