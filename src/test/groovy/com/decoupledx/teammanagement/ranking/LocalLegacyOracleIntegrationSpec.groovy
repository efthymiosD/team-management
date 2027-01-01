package com.decoupledx.teammanagement.ranking

import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayService
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import jakarta.servlet.ServletException
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.function.Supplier
import java.nio.file.Files
import java.nio.file.Path
import java.util.Set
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

/**
 * Private oracle (decision D1, BV-023): the pinned local export drives the
 * NEW batch import machinery (FEAT-003, endpoint 2) with its NON-tournament
 * rows — tournaments are not importable (D2), so the expected totals are the
 * workbook snapshot MINUS the tournament contributions, re-derived
 * independently from the games themselves. Diagnostics stay label-only:
 * neither Spock nor MockMvc prints private rows, even on failure.
 */
@IgnoreIf({ !System.getenv("LEGACY_ORACLE_FILE") })
@AutoConfigureMockMvc(print = NONE)
class LocalLegacyOracleIntegrationSpec extends PostgresIntegrationSpec {

    private static final Set<Integer> TOURNAMENT_ROWS = Set.of(27, 28, 29)
    private static final Set<Integer> GUEST_A_ROWS = Set.of(10, 21, 23)
    private static final Set<Integer> GUEST_B_ROWS = Set.of(24, 25)
    private static final ZoneId SOURCE_ZONE = ZoneId.of("Europe/Warsaw")

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired TransactionRunner tx
    @Autowired MatchRatingFactsApi ratingFacts
    @Autowired ForecastReplayService forecasts

    @DynamicPropertySource
    static void oracleProperties(DynamicPropertyRegistry registry) {
        // The payload is one batch; the bound only needs to exceed its size.
        registry.add("app.import.max-games", { 64 })
    }

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    def "the pinned export's non-tournament rows match the workbook totals minus tournaments through the new machinery"() {
        when:
        verifyPrivateExport()

        then:
        noExceptionThrown()
    }

    // Keep diagnostics label-only: Spock and MockMvc must not print private rows even on failure.
    private void verifyPrivateExport() {
        def source = json.readValue(Files.readAllBytes(Path.of(System.getenv("LEGACY_ORACLE_FILE"))), Map)
        def roster = source.playersAndRankingSnapshot.findAll { it.sourceRosterRow != null }
                .collectEntries { [(it.name): it] }
        def tournament = source.completedMatchHistory.findAll { it.sourceRow.intValue() in TOURNAMENT_ROWS }
        def payloadGames = source.completedMatchHistory.findAll { !(it.sourceRow.intValue() in TOURNAMENT_ROWS) }
        def derived = expectedFromGames(payloadGames)
        def referenced = referencedNames(payloadGames)
        def expected = workbookMinusTournaments(roster, tournament, payloadGames, derived)

        def actor = JwtSupport.account("local-oracle-admin")
        def team = response(post("/api/teams").contentType("application/json").content('{"name":"Local oracle"}')
                .with(actor), 201, "team creation")
        long baselineRevision = jdbc.queryForObject("SELECT revision FROM player_rating_publication", Long)

        def ordered = payloadGames.sort { it.sourceRow }
        def workbookRowOf = ordered.withIndex().collectEntries { game, index -> [(index + 1): game.sourceRow] }
        def first = response(post("/api/teams/{id}/matches/import", team.teamId)
                .with(actor).contentType("application/json")
                .content(json.writeValueAsBytes([games: payload(ordered)])), 200, "first import")
        check(first.importedResults == payloadGames.size(), "non-tournament result count")
        check(first.historicalPlayers == referenced.size(), "historical profile count")

        def board = response(get("/api/teams/{id}/leaderboard", team.teamId).with(actor), 200, "leaderboard")
        def rows = board.fullList.findAll { it.profileId != team.members.find { it.mine }.profileId }
        check(rows.size() == referenced.size(), "roster and rank counts")
        def appRows = rows.collectEntries { [(it.fullName):
                [it.games, it.wins, it.draws, it.losses, it.points]] }
        // The independent derivation covers EVERY referenced name (roster
        // players cross-checked against the workbook-minus-tournament
        // snapshot, non-roster participants from the games alone).
        def extraDerived = derived.keySet().findAll { !appRows.containsKey(it) }
        check(appRows == derived, "all independently derived counters " + diffShape(appRows, derived) + " extraDerivedCount=" + extraDerived.size() + " referencedExtraCount=" + referenced.count { !appRows.containsKey(it) })
        def career = jdbc.queryForList("SELECT full_name, games, wins, draws, losses, points FROM career_stats")
        check(career.collectEntries { [(it.full_name): [it.games, it.wins, it.draws, it.losses, it.points]] } ==
                derived, "all career counters")

        verifyNamedSides(ordered, workbookRowOf)
        verifyGuestSlots(workbookRowOf)
        verifyPlayedTimesAndEligibility()

        def publication = jdbc.queryForList("SELECT * FROM player_rating_publication")
        check(publication.first().result_revision == 1 && publication.first().revision == baselineRevision + 1,
                "single publication")
        verifyForecastComparison(payloadGames.size())
        // Identity is the kick-off instant (plan v2 D12): the re-paste
        // surfaces the duplicates warning, and the confirmed SKIP resolves
        // to the no-op outcome (zero counts, nothing re-stamped).
        def warning = response(post("/api/teams/{id}/matches/import", team.teamId)
                .with(actor).contentType("application/json")
                .content(json.writeValueAsBytes([games: payload(ordered)])), 409, "repeat warning")
        check(warning.title == "IMPORT_KICKOFF_CONFLICT", "kickoff warning")
        def repeat = response(post("/api/teams/{id}/matches/import", team.teamId)
                .with(actor).contentType("application/json")
                .content(json.writeValueAsBytes([games: payload(ordered), kickOffAction: "SKIP"])),
                200, "skip re-submit")
        check([repeat.importedResults, repeat.replacedResults, repeat.historicalPlayers, repeat.seasonId] ==
                [0, 0, 0, null], "no-op response")
        check(publication == jdbc.queryForList("SELECT * FROM player_rating_publication"), "no new publication")
        check(board == response(get("/api/teams/{id}/leaderboard", team.teamId).with(actor), 200, "repeat board"),
                "unchanged leaderboard")
    }

    /// The independent derivation: per player the workbook snapshot totals
    /// minus this player's tournament contributions. Cross-checked against a
    /// plain recomputation from the imported (non-tournament) games — the
    /// caller's `derived` map is the source the app rows are compared to.
    private static Map workbookMinusTournaments(Map roster, List tournament, List payloadGames,
            Map derived) {
        Map tournamentTotals = [:].withDefault { [0, 0, 0, 0, 0] }
        tournament.each { game ->
            [game.teamA, game.teamB].eachWithIndex { side, index ->
                side.each { name ->
                    def outcome = outcomeOf(game, index)
                    def total = tournamentTotals[name]
                    total[0] += 1
                    if (outcome == 'W') { total[1] += 1; total[4] += 3 } else if (outcome == 'D') {
                        total[2] += 1; total[4] += 1
                    } else {
                        total[3] += 1
                    }
                }
            }
        }
        def expected = roster.collectEntries { name, player ->
            def t = tournamentTotals[name] ?: [0, 0, 0, 0, 0]
            def workbookMinus = [player.games - t[0], player.wins - t[1], player.draws - t[2],
                                 player.losses - t[3], player.points - t[4]]
            check(derived.getOrDefault(name, [0, 0, 0, 0, 0]) == workbookMinus,
                    "workbook integrity for the non-tournament cohort")
            [(name): workbookMinus]
        }
        check(derived.findAll { !roster.containsKey(it.key) }.values().every { it[0] > 0 },
                "non-roster participants hold games")
        return expected
    }

    private static Map expectedFromGames(List games) {
        Map totals = [:]
        games.each { game ->
            [game.teamA, game.teamB].eachWithIndex { side, index ->
                side.each { name ->
                    def total = totals[name]
                    if (total == null) {
                        total = [0, 0, 0, 0, 0]
                        totals[name] = total
                    }
                    def outcome = outcomeOf(game, index)
                    total[0] += 1
                    if (outcome == 'W') { total[1] += 1; total[4] += 3 } else if (outcome == 'D') {
                        total[2] += 1; total[4] += 1
                    } else {
                        total[3] += 1
                    }
                }
            }
        }
        totals
    }

    /// Name-free aggregate diff: the sorted totals multisets tell whether the
    /// discrepancy is attribution (rows present/absent) or counting.
    private static String diffShape(Map appRows, Map expectedRows) {
        def appTuples = appRows.values().toSorted()
        def expectedTuples = expectedRows.values().toSorted()
        def tupleDiff = appTuples == expectedTuples ? "none" : "present"
        return "[app rows: " + appRows.size() + ", expected rows: " + expectedRows.size() + ", tuple diff: " + tupleDiff + "]"
    }

    private static char outcomeOf(Map game, int index) {
        def a = game.teamAScore
        def b = game.teamBScore
        if (a == b) return 'D'
        return (index == 0 ? a > b : b > a) ? 'W' : 'L'
    }

    private static Set<String> referencedNames(List games) {
        games.collectMany { it.teamA + it.teamB }.toSet()
    }

    /// The batch payload: an ISO-8601 OFFSET kick-off derived from the
    /// workbook's local date/time in its source zone (Warsaw), the pinned
    /// guest slots and the raw names.
    private static List payload(List games) {
        games.collect { game ->
            def local = LocalDateTime.parse(game.date + "T" + game.start)
            [label: "Workbook row " + game.sourceRow,
             kickOff: local.atZone(SOURCE_ZONE).toOffsetDateTime().toString(),
             scoreA: game.teamAScore, scoreB: game.teamBScore,
             sideA: game.teamA, sideB: game.teamB,
             guestsA: GUEST_A_ROWS.contains(game.sourceRow.intValue()) ? 1 : 0,
             guestsB: GUEST_B_ROWS.contains(game.sourceRow.intValue()) ? 1 : 0]
        }
    }

    private void verifyNamedSides(List payloadGames, Map workbookRowOf) {
        def named = jdbc.queryForList("SELECT r.source_row, s.side, s.full_name "
                + "FROM match_results r JOIN result_sides s ON r.id = s.result_id")
        def sides = named.groupBy { [workbookRowOf[it.source_row], it.side] }.collectEntries { key, values ->
            [(key): values*.full_name.toSet()]
        }
        check(payloadGames.every { sides[[it.sourceRow, "A"]] == it.teamA.toSet() &&
                sides[[it.sourceRow, "B"]] == it.teamB.toSet() }, "all named sides")
    }

    private void verifyGuestSlots(Map workbookRowOf) {
        def facts = jdbc.queryForList("SELECT source_row, guests_a, guests_b FROM match_results")
        check(facts.findAll { it.guests_a || it.guests_b }.collectEntries {
            [(workbookRowOf[it.source_row]): [it.guests_a, it.guests_b]]
        } == [10: [1, 0], 21: [1, 0], 23: [1, 0], 24: [0, 1], 25: [0, 1]], "pinned guest slots")
    }

    private void verifyPlayedTimesAndEligibility() {
        def facts = jdbc.queryForList("SELECT source_row, played_at, played_zone, played_time_policy, "
                + "rating_eligible, rating_format FROM match_results")
        check(facts.every { it.rating_eligible && it.played_time_policy == "CLIENT_OFFSET_V1" &&
                it.rating_format == "IMPORT_ORDINARY" }, "resolved eligibility for every row")
        check(facts*.played_zone.toSet() == ["+01:00", "+02:00"].toSet(), "source-zone offsets")
    }

    private void verifyForecastComparison(int matches) {
        def report = tx.run({
            ratingFacts.lockRevision()
            def rows = ratingFacts.pageAfter(null, null, matches)
            if (rows.size() != matches || ratingFacts.unresolvedPlayedTimes() != 0) {
                throw new IllegalStateException("Unexpected forecast source counts")
            }
            rows.collect {
                new RatingReplayGameDataValue(it.sourceKey(), it.playedAt(), it.eligible(), it.scoreA(),
                        it.scoreB(), it.sideA(), it.sideB(), it.guestsA(), it.guestsB())
            }
        } as Supplier)
        def comparison = forecasts.compare(report)
        check(comparison.missingOrIneligible() == 0, "offline missing data")
        println "Historical forecast comparison (aggregate only): ${comparison}"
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

    private static void check(boolean valid, String label) {
        if (!valid) {
            throw new IllegalStateException("Local legacy oracle mismatch: " + label)
        }
    }
}
