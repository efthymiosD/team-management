package com.decoupledx.teammanagement.testinfra

import java.nio.file.Files
import java.nio.file.Path
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.postgresql.PostgreSQLContainer
import spock.lang.Specification

/**
 * Base for every integration spec: ONE shared PostgreSQL Testcontainers
 * container per JVM, fixed clock, empty issuer (dev-key fallback — Keycloak is
 * never required), autowired JdbcTemplate for raw-SQL assertions.
 *
 * Carried over from the Reservation System's PostgresIntegrationTest, ported to
 * Spock. Testcontainers 2.x: @ServiceConnection + PostgreSQLContainer is broken,
 * so the container is started statically and wired via @DynamicPropertySource.
 */
@SpringBootTest(properties = [
        "app.clock.fixed-instant=2026-09-01T10:00:00Z",
        "app.security.issuer-uri=",
        "app.match.ballot.worker-initial-delay=PT24H"
])
abstract class PostgresIntegrationSpec extends Specification {

    /**
     * max_connections is raised well above the default 100: the suite keeps
     * ONE cached Spring context per property-set alive for the whole JVM and
     * each carries its own connection pool — the extra FEAT-004 contexts
     * (flag-off / spy-bean variants) exhausted the default budget
     * ("too many clients already" on Flyway startup).
     */
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withCommand("postgres", "-c", "max_connections=300")

    /**
     * Per-JVM temp upload dir: integration tests must NEVER write into the
     * developer's real `uploads/` directory (they upload 1–2-byte fixture
     * "images" that would sit next to real uploads and render as broken
     * images in the running dev app).
     */
    static final Path TEST_UPLOADS_DIR = Files.createTempDirectory("tm-test-uploads")

    static {
        POSTGRES.start()
    }

    @Autowired
    JdbcTemplate jdbc

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES.&getJdbcUrl)
        registry.add("spring.datasource.username", POSTGRES.&getUsername)
        registry.add("spring.datasource.password", POSTGRES.&getPassword)
        registry.add("app.uploads.dir", TEST_UPLOADS_DIR.&toString)
    }

    /**
     * Truncates the given tables so specs stay order-independent. The match
     * tables AND the ranking tables are ALWAYS included (deduped): they
     * FK-reference teams/player_profiles/matches, so any spec truncating
     * those must truncate the referencing tables in the SAME statement
     * (single TRUNCATE — FK ordering is a non-issue).
     */
    /**
     * Bounded wait for the ASYNC event reactions (the publication registry
     * delivers after the publishing transaction commits): runs the probe
     * closure repeatedly until it completes WITHOUT a thrown assertion and
     * returns true, or the deadline passes. The reaction window is
     * sub-second under test; every eventual-consistency assertion uses this
     * instead of a sleep.
     */
    boolean awaitReaction(long timeoutMillis, groovy.lang.Closure<Boolean> probe) {
        long deadline = System.currentTimeMillis() + timeoutMillis
        while (true) {
            try {
                if (probe.call()) {
                    return true
                }
            } catch (AssertionError | RuntimeException ignored) {
                // the probe's own assertions count as "not yet"
            }
            if (System.currentTimeMillis() >= deadline) {
                return false
            }
            Thread.sleep(50)
        }
    }

    void truncate(String... tables) {
        // Archive and result listeners may still be using these tables after the request returns.
        assert awaitReaction(10_000) {
            jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        }
        List<String> all = new ArrayList<>(Arrays.asList(tables));
        for (String autoTable : ["matches", "match_ballots", "match_participant_snapshots", "match_ballot_closes",
                                  "proposal_input_snapshots", "proposal_shadow_observations",
                                 "assignment_proposals", "assignment_sides", "proposal_strengths", "proposal_generations",
                                 "assignment_history", "match_results", "result_sides",
                                 "seasons", "player_stats", "career_stats", "player_preferred_positions",
                                 "season_ranking_rows", "season_ranking_archives", "import_batches",
                                 "player_registration_orders", "player_ratings", "player_rating_aliases",
                                 "player_rating_exclusions", "match_result_rating_revision",
                                 "player_rating_identity_revision", "player_rating_publication"]) {
            if (!all.contains(autoTable)) {
                all.add(autoTable);
            }
        }
        jdbc.update("TRUNCATE " + String.join(", ", all))
        jdbc.update("INSERT INTO match_result_rating_revision DEFAULT VALUES")
        jdbc.update("INSERT INTO player_rating_identity_revision DEFAULT VALUES")
        jdbc.update("INSERT INTO player_rating_publication DEFAULT VALUES")
    }
}
