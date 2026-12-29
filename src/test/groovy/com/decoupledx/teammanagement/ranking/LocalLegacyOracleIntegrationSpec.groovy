package com.decoupledx.teammanagement.ranking

import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayService
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import jakarta.servlet.ServletException
import java.nio.file.Files
import java.nio.file.Path
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import spock.lang.IgnoreIf
import tools.jackson.databind.ObjectMapper

import static org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

@IgnoreIf({ !System.getenv("LEGACY_ORACLE_FILE") })
@AutoConfigureMockMvc(print = NONE)
class LocalLegacyOracleIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired TransactionRunner tx
    @Autowired MatchRatingFactsApi ratingFacts
    @Autowired ForecastReplayService forecasts

    @DynamicPropertySource
    static void oracleProperties(DynamicPropertyRegistry registry) {
        registry.add("app.ranking.legacy-import-file", { System.getenv("LEGACY_ORACLE_FILE") ?: "" })
    }

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    def "test_BV-014_BV-016_BV-064_BV-065 pinned local export matches all workbook roster totals and ranks"() {
        when:
        verifyPrivateExport()

        then:
        noExceptionThrown()
    }

    // Keep diagnostics label-only: Spock and MockMvc must not print private rows even on failure.
    private void verifyPrivateExport() {
        def actor = JwtSupport.account("local-oracle-admin")
        def team = response(post("/api/teams").contentType("application/json").content('{"name":"Local oracle"}')
                .with(actor), 201, "team creation")
        long baselineRevision = jdbc.queryForObject("SELECT revision FROM player_rating_publication", Long)
        def first = response(post("/api/teams/{id}/legacy-import", team.teamId)
                .with(actor), 200, "first import")
        check(first.importedResults == 28, "completed result count")
        def board = response(get("/api/teams/{id}/leaderboard", team.teamId).with(actor), 200, "leaderboard")
        def rows = board.fullList.findAll { it.profileId != team.members.find { it.mine }.profileId }
        check(rows.size() == 32 && rows.count { it.rank != null } == 31, "roster and rank counts")
        def ranked = rows.findAll { it.rank != null }.collectEntries { [(it.rank): boardTuple(it)] }
        check(ranked[1] == [21, 12, 3, 6, 39, 39, "PLATINUM"], "section 7 rank 1")
        check(ranked[2] == [19, 12, 1, 6, 37, 37, "PLATINUM"], "section 7 rank 2")
        check(ranked[7] == [19, 7, 1, 11, 22, 22, "GOLD"], "section 7 rank 7")
        check(ranked[28] == [1, 0, 0, 1, 0, 0, "BRONZE"], "section 7 rank 28")
        check(boardTuple(rows.find { it.rank == null }) == [0, 0, 0, 0, 0, 0, null], "section 7 zero games")

        def source = json.readValue(Files.readAllBytes(Path.of(System.getenv("LEGACY_ORACLE_FILE"))), Map)
        def roster = source.playersAndRankingSnapshot.findAll { it.sourceRosterRow != null }
        def expected = roster.collectEntries { [(it.name): [it.games, it.wins, it.draws, it.losses, it.points]] }
        check(rows.collectEntries { [(it.fullName): it.rank] } ==
                roster.collectEntries { [(it.name): it.rank] }, "all source ranks")
        def career = jdbc.queryForList("SELECT full_name, games, wins, draws, losses, points FROM career_stats")
        check(career.collectEntries { [(it.full_name): [it.games, it.wins, it.draws, it.losses, it.points]] } ==
                expected, "all career counters")
        def season = jdbc.queryForList("SELECT * FROM player_stats")
        check(season.collectEntries { [(it.full_name): [it.games, it.wins, it.draws, it.losses, it.points]] } ==
                expected, "all season counters")
        check(season.collectEntries { [(it.full_name): it.registration_order] } ==
                roster.collectEntries { [(it.name): it.sourceRosterRow] }, "all source registration orders")

        def facts = jdbc.queryForList("SELECT * FROM match_results ORDER BY played_at, rating_source_key")
        check(facts.every { it.rating_eligible && it.played_zone == "Europe/Warsaw" }, "initial replay eligibility")
        def tournament = facts.findAll { it.rating_format == "LEGACY_TOURNAMENT" }
        check(tournament*.source_row == [27, 28, 29] && tournament*.played_at.toSet().size() == 1, "tournament facts")
        def ordinary = facts.findAll { it.rating_format == "LEGACY_ORDINARY" }
        check(ordinary.size() == 25 && ordinary.count { !it.guests_a && !it.guests_b } == 20, "ordinary cohorts")
        check(facts.findAll { it.guests_a || it.guests_b }.collectEntries {
            [(it.source_row): [it.guests_a, it.guests_b]]
        } == [10: [1, 0], 21: [1, 0], 23: [1, 0], 24: [0, 1], 25: [0, 1]], "pinned guest slots")
        verifyNamedSidesAndRatings(source.completedMatchHistory)

        def publication = jdbc.queryForList("SELECT * FROM player_rating_publication")
        check(publication.first().result_revision == 1 && publication.first().revision == baselineRevision + 1,
                "single publication")
        verifyForecastComparison()
        def repeat = response(post("/api/teams/{id}/legacy-import", team.teamId)
                .with(actor), 200, "repeat import")
        check(repeat == [importedPlayers: 0, importedResults: 0], "no-op response")
        check(publication == jdbc.queryForList("SELECT * FROM player_rating_publication"), "no new publication")
        check(board == response(get("/api/teams/{id}/leaderboard", team.teamId).with(actor), 200, "repeat board"),
                "unchanged leaderboard")
    }

    private void verifyForecastComparison() {
        def report = ForecastReplayFixture.evaluate(tx, ratingFacts, forecasts)
        check(report.missingOrIneligible() == 0, "offline missing data")
        def cohorts = [report.ordinary(), report.completeNamed()]
        check(cohorts*.matches() == [25, 20] && cohorts*.guestSlots() == [5, 0], "offline cohorts")
        check(cohorts.every { cohort ->
            cohort.models().size() == 4 && cohort.models().every { it.predictions() == cohort.matches() } &&
                    cohort.models().drop(1).every { it.calibration()*.matches().sum() == cohort.matches() }
        }, "offline paired model and calibration counts")
        check(Math.abs(report.ordinary().models().first().expectedScoreMse() - 0.24d) < 1e-12d &&
                Math.abs(report.completeNamed().models().first().expectedScoreMse() - 0.2375d) < 1e-12d,
                "offline neutral baseline")
        println "Historical forecast comparison (aggregate only): ${report}"
    }

    private void verifyNamedSidesAndRatings(List<Map> sourceGames) {
        def named = jdbc.queryForList("""
                SELECT r.source_row, s.side, s.full_name
                FROM match_results r JOIN result_sides s ON r.id = s.result_id
                """)
        def sides = named.groupBy { [it.source_row, it.side] }.collectEntries { key, values ->
            [(key): values*.full_name.toSet()]
        }
        check(sourceGames.every { sides[[it.sourceRow, "A"]] == it.teamA.toSet() &&
                sides[[it.sourceRow, "B"]] == it.teamB.toSet() }, "all named sides")
        def rated = jdbc.queryForList("""
                SELECT p.full_name, rating.rated_appearances FROM player_ratings rating
                JOIN player_profiles p ON p.id = rating.profile_id
                """)
        def appearances = named.countBy { it.full_name }
        check(rated.every { it.rated_appearances == appearances[it.full_name] } &&
                rated.countBy { it.full_name } == appearances.collectEntries { name, _ -> [(name): 2] },
                "all replayed named appearances")
        check(jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer) == 1, "unchanged roster")
        check(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer) == 1, "no imported accounts")
    }

    private Map response(def request, int status, String label) {
        try {
            def response = mvc.perform(request).andReturn().response
            check(response.status == status, label)
            json.readValue(response.contentAsByteArray, Map)
        } catch (ServletException failure) {
            throw new IllegalStateException("Local legacy oracle request failed: " + label)
        }
    }

    private static List boardTuple(Map row) {
        [row.games, row.wins, row.draws, row.losses, row.points, row.careerPoints, row.careerTier]
    }

    private static void check(boolean valid, String label) {
        if (!valid) {
            throw new IllegalStateException("Local legacy oracle mismatch: " + label)
        }
    }
}
