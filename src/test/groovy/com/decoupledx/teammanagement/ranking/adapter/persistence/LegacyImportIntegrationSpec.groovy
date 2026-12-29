package com.decoupledx.teammanagement.ranking.adapter.persistence

import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.playerprofile.domain.port.ForecastReplayService
import com.decoupledx.teammanagement.ranking.ForecastReplayFixture
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetDataValue
import com.decoupledx.teammanagement.ranking.domain.port.LegacyDatasetSource
import com.decoupledx.teammanagement.ranking.domain.port.LegacyGameDataValue
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import com.decoupledx.teammanagement.testinfra.WebUserSupport
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.mockito.Mockito.verifyNoInteractions
import static org.mockito.Mockito.when
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

@AutoConfigureMockMvc
class LegacyImportIntegrationSpec extends PostgresIntegrationSpec {

    private static final String ADMIN = "legacy-admin"
    private static final String MEMBER = "legacy-member"

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired TransactionRunner tx
    @Autowired MatchRatingFactsApi ratingFacts
    @Autowired ForecastReplayService forecasts
    @MockitoBean LegacyDatasetSource source

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    def "test_BV-015_BV-016_BV-064 import is synchronous, preserves every roster counter and repeats without writes"() {
        given:
        String team = createTeam()
        def dataset = syntheticDataset()
        when(source.load()).thenReturn(dataset)
        def expected = expectedRows(dataset)
        long baselineRevision = jdbc.queryForObject("SELECT revision FROM player_rating_publication", Long)

        when:
        def imported = importHistory(team)
        def board = leaderboard(team)
        def before = snapshot()
        def repeated = importHistory(team)

        then:
        imported == [importedPlayers: 33, importedResults: 28]
        repeated == [importedPlayers: 0, importedResults: 0]
        snapshot() == before
        leaderboard(team) == board
        before.results.size() == 28
        before.season.size() == 32
        before.career.size() == 32
        before.publication.first().result_revision == 1
        before.publication.first().revision == baselineRevision + 1
        jdbc.queryForObject("SELECT mapping_version FROM legacy_imports", String) == dataset.mappingVersion()
        rowsByName(before.season) == expected
        rowsByName(before.career) == expected
        before.season.collectEntries { [(it.registration_order.intValue()): it.full_name] } == dataset.roster()

        and:
        def ranked = board.fullList.findAll { it.rank != null }
        ranked*.rank == (1..31).toList()
        ranked*.fullName == expected.findAll { _, totals -> totals[0] > 0 }.keySet().toList().sort { a, b ->
            def left = expected[a]
            def right = expected[b]
            (right[4] <=> left[4]) ?:
                    (Math.round(1000d * right[1] / right[0]) <=> Math.round(1000d * left[1] / left[0])) ?:
                    (dataset.roster().find { it.value == a }.key <=> dataset.roster().find { it.value == b }.key)
        }
        board.fullList.find { it.fullName == player(32) }.subMap(["games", "rank", "careerTier"]) ==
                [games: 0, rank: null, careerTier: null]
    }

    def "test_BV-017 historical players and career tiers are visible without adding members"() {
        given:
        String team = createTeam()
        addMember(team)
        def before = request(get("/api/teams/{id}", team), MEMBER)
        def gridBefore = gridLinks(team)
        when(source.load()).thenReturn(syntheticDataset())

        when:
        importHistory(team)

        then:
        request(get("/api/teams/{id}", team), MEMBER) == before
        gridBefore.toSet() == before.members.collect { "/teams/${team}/members/${it.profileId}".toString() }.toSet()
        gridLinks(team) == gridBefore
        def historical = leaderboard(team, MEMBER).fullList.findAll { it.fullName.startsWith("History ") }
        historical.size() == 32
        historical.find { it.fullName == player(1) }.careerTier == "LEGEND"
        !leaderboard(team, MEMBER).fullList.any { it.fullName == "Outside workbook roster" }
    }

    def "test_BV-065 maps guests once, includes tournament in replay, and separates the ordinary cohorts"() {
        given:
        String team = createTeam()
        when(source.load()).thenReturn(syntheticDataset())

        when:
        importHistory(team)

        then:
        def facts = jdbc.queryForList("""
                SELECT source_row, rating_format, rating_eligible, guests_a, guests_b,
                       played_at, played_zone, played_time_policy, rating_source_key
                FROM match_results ORDER BY played_at, rating_source_key
                """)
        facts.findAll { it.rating_format == "LEGACY_TOURNAMENT" }*.source_row == [27, 28, 29]
        facts.findAll { it.source_row in [9, 10] }*.source_row == [9, 10]
        facts.find { it.source_row == 9 }.played_at == facts.find { it.source_row == 10 }.played_at
        facts.findAll { it.rating_format == "LEGACY_ORDINARY" }.size() == 25
        facts.count { it.rating_format == "LEGACY_ORDINARY" && it.guests_a == 0 && it.guests_b == 0 } == 20
        facts.findAll { it.guests_a || it.guests_b }
                .collectEntries { [(it.source_row): [it.guests_a, it.guests_b]] } ==
                [10: [1, 0], 21: [1, 0], 23: [1, 0], 24: [0, 1], 25: [0, 1]]
        facts.last().played_at == facts.find { it.source_row == 26 }.played_at
        facts.every { it.rating_eligible && it.played_zone == "Europe/Warsaw" &&
                it.played_time_policy == "WARSAW_LOCAL_REQUIRE_UNIQUE_OFFSET_V1" }
        facts.first().played_at.toInstant() == Instant.parse("2026-07-02T18:00:00Z")
        jdbc.queryForObject("""
                SELECT min(rated_appearances) FROM player_ratings r JOIN player_profiles p ON r.profile_id = p.id
                WHERE p.full_name = ?
                """, Long, player(31)) == 3
        jdbc.queryForObject("""
                SELECT min(mean) FROM player_ratings r JOIN player_profiles p ON r.profile_id = p.id
                WHERE p.full_name = ?
                """, Double, player(31)) > 25d
        jdbc.queryForObject("SELECT count(*) FROM result_sides", Integer) ==
                syntheticDataset().games().sum { it.sideA().size() + it.sideB().size() }
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 34
        jdbc.queryForObject("SELECT count(*) FROM player_ratings", Integer) == 64
        jdbc.queryForObject("SELECT count(*) FROM accounts", Integer) == 1
        jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer) == 1
        jdbc.queryForObject("""
                SELECT count(*) FROM player_profiles WHERE account_id IS NULL AND claim_token_hash IS NULL
                    AND phone IS NULL AND created_at = updated_at AND version = 0
                """, Integer) == 33
        jdbc.queryForObject("""
                SELECT count(*) FROM match_results WHERE match_id IS NULL AND dataset_id = 'synthetic-legacy'
                    AND played_source_local IS NOT NULL AND created_at = updated_at AND created_by = updated_by
                    AND version = 0
                """, Integer) == 28
    }

    def "test_BV-065 unresolved Warsaw timestamps count in standings but not ratings"() {
        given:
        String team = createTeam()
        def times = ["2026-03-29T02:30", "2026-10-25T02:30", "malformed"]
        when(source.load()).thenReturn(new LegacyDatasetDataValue("synthetic-unresolved", "test-v1", [2: "A", 3: "B"],
                times.withIndex().collect { stamp, index ->
                    new LegacyGameDataValue(index + 1, stamp, stamp, false, 1, 0, 0, 0, ["A"], ["B"])
                }))

        when:
        importHistory(team)

        then:
        jdbc.queryForList("SELECT played_source_local FROM match_results ORDER BY source_row", String) == times
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE played_at IS NULL AND NOT rating_eligible",
                Integer) == 3
        leaderboard(team).fullList.find { it.fullName == "A" }.points == 9
        jdbc.queryForObject("SELECT count(*) FROM player_ratings", Integer) == 0
    }

    def "four chronological forecasts share each ordinary cohort without changing served history"() {
        given:
        String team = createTeam()
        when(source.load()).thenReturn(syntheticDataset())
        importHistory(team)
        def before = snapshot()

        when:
        def comparison = ForecastReplayFixture.evaluate(tx, ratingFacts, forecasts)

        then:
        comparison.missingOrIneligible() == 0
        comparison.ordinary().matches() == 25
        comparison.completeNamed().matches() == 20
        comparison.ordinary().guestSlots() == 5
        comparison.completeNamed().guestSlots() == 0
        [comparison.ordinary(), comparison.completeNamed()].each { cohort ->
            def (neutral, classic, constant, margin) = cohort.models()
            assert cohort.models()*.predictions() == [cohort.matches()] * 4
            assert neutral.expectedScoreMse() == 0.25d && neutral.brier() == null
            assert classic.expectedScoreMse() == margin.expectedScoreMse()
            assert classic.expectedScoreMse() < constant.expectedScoreMse()
            assert constant.expectedScoreMse() < neutral.expectedScoreMse()
            assert [classic, constant, margin].every { model ->
                model.brier() > 0 && model.calibration()*.matches().sum() == cohort.matches() &&
                        model.calibration().every { it.observedFrequencies().aWins() == 1d }
            }
        }
        snapshot() == before
    }

    def "test_BV-064 failure during career write rolls back registrations, results and rating publication"() {
        given:
        String team = createTeam()
        when(source.load()).thenReturn(syntheticDataset())
        def before = snapshot()
        jdbc.update("ALTER TABLE career_stats ADD CONSTRAINT test_import_rollback CHECK (games < 0) NOT VALID")

        when:
        def failure = mvc.perform(post("/api/teams/{id}/legacy-import", team)
                .with(JwtSupport.account(ADMIN))).andReturn().response

        then:
        failure.status == 500
        snapshot() == before
        jdbc.queryForObject("SELECT count(*) FROM legacy_imports", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM player_registration_orders", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM result_sides", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM seasons", Integer) == 0

        cleanup:
        jdbc.update("ALTER TABLE career_stats DROP CONSTRAINT test_import_rollback")
    }

    def "test_BV-064 invalid historical #kind returns #title and rolls back an earlier valid result"() {
        given:
        String team = createTeam()
        String local = "2026-07-02T20:00"
        def good = new LegacyGameDataValue(2, local, local, false, 1, 0, 0, 0, ["A"], ["B"])
        def bad = new LegacyGameDataValue(3, local, local, false, score, 0, 0, 0, ["A"], sideB)
        when(source.load()).thenReturn(new LegacyDatasetDataValue("invalid-source", "test-v1",
                [2: "A", 3: "B"], [good, bad]))
        def before = snapshot()

        when:
        def failure = mvc.perform(post("/api/teams/{id}/legacy-import", team)
                .with(JwtSupport.account(ADMIN))).andReturn().response

        then:
        failure.status == 400
        json.readValue(failure.contentAsByteArray, Map).title == title
        snapshot() == before
        jdbc.queryForObject("SELECT count(*) FROM result_sides", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM legacy_imports", Integer) == 0

        where:
        kind         | score | sideB | title
        "score"      | -1    | ["B"] | "RESULT_SIDES_INVALID"
        "empty side" | 1     | []    | "RESULT_SIDES_INVALID"
        "duplicate"  | 1     | ["A"] | "RESULT_PARTICIPANT_DUPLICATED"
    }

    def "team member and unrelated platform admin are rejected before reading the export"() {
        given:
        String team = createTeam()
        addMember(team)

        expect:
        mvc.perform(post("/api/teams/{id}/legacy-import", team).with(JwtSupport.account(MEMBER)))
                .andReturn().response.status == 403
        mvc.perform(post("/api/teams/{id}/legacy-import", team).with(JwtSupport.admin("unrelated")))
                .andReturn().response.status == 403
        verifyNoInteractions(source)
        jdbc.queryForObject("SELECT count(*) FROM legacy_imports", Integer) == 0
    }

    def "test_BV-017 exact-name linking is confined to the destination team roster"() {
        given:
        String team = createTeam()
        String other = createTeam("Other test team")
        def reusable = register(team, player(1))
        def unrelated = register(other, player(2))
        when(source.load()).thenReturn(syntheticDataset())

        when:
        def outcome = importHistory(team)

        then:
        outcome.importedPlayers == 32
        def board = leaderboard(team)
        board.fullList.find { it.fullName == player(1) }.profileId == reusable
        board.fullList.find { it.fullName == player(2) }.profileId != unrelated
        leaderboard(other).fullList.find { it.profileId == unrelated }.games == 0
    }

    def "test_BV-064 concurrent identical requests commit and publish only one batch"() {
        given:
        String team = createTeam()
        def dataset = syntheticDataset()
        def ready = new CountDownLatch(2)
        def workers = Executors.newFixedThreadPool(2)
        when(source.load()).thenAnswer {
            ready.countDown()
            if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Import requests did not overlap")
            dataset
        }

        when:
        def attempts = [workers.submit({ importHistory(team) } as Callable),
                        workers.submit({ importHistory(team) } as Callable)]
        def results = attempts.collect { it.get(10, TimeUnit.SECONDS) }

        then:
        results*.importedResults.sort() == [0, 28]
        results*.importedPlayers.sort() == [0, 33]
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 28
        jdbc.queryForObject("SELECT revision FROM match_result_rating_revision", Long) == 1
        jdbc.queryForObject("SELECT result_revision FROM player_rating_publication", Long) == 1

        cleanup:
        workers.shutdownNow()
    }

    private String createTeam(String name = "Historical test") {
        request(post("/api/teams").contentType("application/json").content(json.writeValueAsBytes([name: name])),
                ADMIN, 201).teamId
    }

    private String register(String team, String name) {
        request(post("/api/teams/{id}/members", team).contentType("application/json")
                .content(json.writeValueAsBytes([fullName: name, phone: "+48 555 555 555"])),
                ADMIN, 201).profileId
    }

    private void addMember(String team) {
        def invite = request(post("/api/teams/{id}/invites", team), ADMIN, 201)
        request(post("/api/teams/{id}/join/{token}", team, invite.rawToken), MEMBER, 201)
    }

    private Map importHistory(String team) {
        request(post("/api/teams/{id}/legacy-import", team), ADMIN)
    }

    private Map leaderboard(String team, String actor = ADMIN) {
        request(get("/api/teams/{id}/leaderboard", team), actor)
    }

    private List<String> gridLinks(String team) {
        def page = mvc.perform(get("/teams/{id}", team).with(WebUserSupport.webUser(MEMBER))).andReturn().response
        assert page.status == 200
        (page.contentAsString =~ /class="member-card" href="([^"]+)"/).collect { it[1] }
    }

    private Map request(def request, String actor, int status = 200) {
        def response = mvc.perform(request.with(JwtSupport.account(actor))).andReturn().response
        assert response.status == status
        json.readValue(response.contentAsByteArray, Map)
    }

    private Map snapshot() {
        [profiles: jdbc.queryForList("SELECT * FROM player_profiles ORDER BY id"),
         results: jdbc.queryForList("SELECT * FROM match_results ORDER BY id"),
         season: jdbc.queryForList("SELECT * FROM player_stats ORDER BY profile_id"),
         career: jdbc.queryForList("SELECT * FROM career_stats ORDER BY profile_id"),
         ratings: jdbc.queryForList("SELECT * FROM player_ratings ORDER BY profile_id, model_identifier"),
         revision: jdbc.queryForList("SELECT revision FROM match_result_rating_revision"),
         publication: jdbc.queryForList("SELECT * FROM player_rating_publication")]
    }

    private static Map rowsByName(List<Map> rows) {
        rows.collectEntries { [(it.full_name): [it.games, it.wins, it.draws, it.losses, it.points]] }
    }

    private static Map expectedRows(LegacyDatasetDataValue dataset) {
        dataset.roster().values().collectEntries { name ->
            def played = dataset.games().findAll { name in it.sideA() || name in it.sideB() }
            int wins = played.count { (name in it.sideA() && it.scoreA() > it.scoreB()) ||
                    (name in it.sideB() && it.scoreB() > it.scoreA()) }
            int draws = played.count { it.scoreA() == it.scoreB() }
            [(name): [played.size(), wins, draws, played.size() - wins - draws, 3 * wins + draws]]
        }
    }

    private LegacyDatasetDataValue syntheticDataset() {
        def roster = (1..32).collect { [sourceRosterRow: it + 1, name: player(it)] }
        def games = (2..29).collect { row ->
            boolean tournament = row >= 27
            def a = [player(1), tournament ? player(31) : player(2)]
            def b = [player(3), row == 26 ? "Outside workbook roster" : player((row - 2) % 27 + 4)]
            if (row in [10, 21, 23]) b.add(player(30))
            if (row in [24, 25]) a.add(player(4 + row))
            int day = row == 9 ? 10 : Math.min(row, 26)
            [sourceRow: row, date: LocalDate.of(2026, 7, day).toString(), start: "20:00",
             teamAScore: 5, teamBScore: 0, teamA: a, teamB: b]
        }
        PinnedLegacyMapping.parse("synthetic-legacy", json.valueToTree(
                [playersAndRankingSnapshot: roster, completedMatchHistory: games]))
    }

    private static String player(int number) {
        "History $number"
    }
}
