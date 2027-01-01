package com.decoupledx.teammanagement.ranking

import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box integration over real PostgreSQL: the admin import of
 * HISTORICAL completed matches (FEAT-003, plan v2) — dataset results
 * stamped to the team's OPEN season, exact-name resolution (members first,
 * historical fallback), tournament rows rejected whole, and the KICK-OFF
 * INSTANT identity (D12): a kick-off already imported for the team is a
 * DUPLICATE resolved interactively — the 409 warning lists the existing
 * entries (kick-off + label + score) and the confirmed re-submit carries
 * REPLACE (existing rows overwritten in place: score, re-resolved sides,
 * guests, label; row identity + season stamp preserved; projections re-run)
 * or SKIP (those rows excluded). Collisions with app-scheduled (Match-row)
 * games are SKIP-ONLY. The per-team lock (D11) serializes both import
 * endpoints; the audit ledger records every submission.
 *
 * The bounds are pinned LOW for this spec (max-games 3, max-bytes 2 KB) so
 * the rejection paths stay cheap: every successful batch here stays ≤ 3.
 */
@AutoConfigureMockMvc
class MatchBatchImportIntegrationSpec extends PostgresIntegrationSpec {

    private static final String ADMIN = "match-import-admin"
    private static final String MEMBER = "match-import-member"

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchRatingFactsApi ratingFacts

    private final AtomicInteger phoneSeq = new AtomicInteger()

    @DynamicPropertySource
    static void importBounds(DynamicPropertyRegistry registry) {
        registry.add("app.import.max-games", { 3 })
        registry.add("app.import.max-bytes", { 2048L })
    }

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    // --- fixtures -----------------------------------------------------------

    String teamIdOf(String account, String name) {
        json.readTree(mvc.perform(post("/api/teams").with(JwtSupport.account(account))
                .contentType("application/json").content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("teamId").textValue()
    }

    List<Map> importPlayers(String admin, String teamId, List<String> names) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: names.collect {
                    [fullName: it, phone: "+3069455500" + phoneSeq.incrementAndGet()]
                }])))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readValue(body, Map).imported as List
    }

    Map importMatch(String account, String teamId, Map payload, int status = 200) {
        def response = mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(json.writeValueAsBytes(payload)))
                .andReturn().response
        assert response.status == status
        response.contentAsByteArray.length == 0 ? [:] : json.readValue(response.contentAsByteArray, Map)
    }

    /** game(index) — deterministic completed game; sideA always wins 3:1. */
    static Map game(int index, List<String> sideA, List<String> sideB, Map overrides = [:]) {
        [label: "Matchday " + index, kickOff: "2026-03-0" + index + "T18:00:00+01:00",
         scoreA: 3, scoreB: 1, sideA: sideA, sideB: sideB, guestsA: 0, guestsB: 0] + overrides
    }

    Map leaderboard(String account, String teamId) {
        json.readValue(mvc.perform(get("/api/teams/" + teamId + "/leaderboard")
                .with(JwtSupport.account(account))).andExpect(status().isOk())
                .andReturn().response.contentAsByteArray, Map)
    }

    /** Seeds one APP-recorded (Match-row) result directly at the data edge —
     *  the full app lifecycle is out of scope here; the row only has to
     *  EXIST for the skip-only collision branch. */
    void seedAppResult(String teamId, String seasonId, String instant) {
        def author = UUID.fromString(jdbc.queryForObject(
                "SELECT id FROM player_profiles LIMIT 1", String))
        def matchId = UUID.randomUUID()
        def playedAt = java.time.OffsetDateTime.ofInstant(java.time.Instant.parse(instant),
                java.time.ZoneOffset.UTC)
        jdbc.update("""
                INSERT INTO matches (id, team_id, starts_at, voting_closes_at, status, duration_minutes,
                    created_by, created_at)
                VALUES (?, ?, ?, ?, 'COMPLETED', 90, ?, now())
                """, matchId, UUID.fromString(teamId), playedAt, playedAt, author)
        jdbc.update("""
                INSERT INTO match_results (id, match_id, team_id, score_a, score_b, season_id,
                    created_by, updated_by, created_at, updated_at, played_at,
                    played_source_local, played_zone, played_time_policy, rating_format, rating_eligible)
                VALUES (?, ?, ?, 1, 0, ?, ?, ?, now(), now(), ?, null, 'UTC', 'APP_MATCH_START_INSTANT',
                    'APP_MATCH', true)
                """, UUID.randomUUID(), matchId, UUID.fromString(teamId), UUID.fromString(seasonId),
                author, author, playedAt)
    }

    Map snapshot() {
        [profiles: jdbc.queryForList("SELECT * FROM player_profiles ORDER BY id"),
         results: jdbc.queryForList("SELECT * FROM match_results ORDER BY id"),
         sides: jdbc.queryForList("SELECT * FROM result_sides ORDER BY result_id, profile_id"),
         batches: jdbc.queryForList("SELECT * FROM import_batches ORDER BY id"),
         season: jdbc.queryForList("SELECT * FROM player_stats ORDER BY profile_id"),
         career: jdbc.queryForList("SELECT * FROM career_stats ORDER BY profile_id"),
         publication: jdbc.queryForList("SELECT * FROM player_rating_publication")]
    }

    // --- scenarios ----------------------------------------------------------

    def "a fresh batch writes dataset rows stamped to the open season (BV-007)"() {
        given: "a team whose members were batch-imported"
        def teamId = teamIdOf(ADMIN, "FC Matches")
        def members = importPlayers(ADMIN, teamId, ["Nick F", "Aris K", "Rios P"])

        when:
        def outcome = importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick F"], ["Aris K"]),
                game(2, ["Nick F", "Rios P"], ["Aris K"], [scoreA: 2, scoreB: 2])]])

        then: "the response carries the counts, the season and the audit hash"
        outcome.importedResults == 2
        outcome.replacedResults == 0
        outcome.historicalPlayers == 0
        outcome.seasonId != null
        outcome.batchHash != null
        and: "the rows carry the submission's dataset id + source rows + labels + resolved times"
        def rows = jdbc.queryForList("SELECT * FROM match_results ORDER BY source_row")
        def datasetId = jdbc.queryForObject(
                "SELECT id::text FROM import_batches WHERE team_id = ?", String, UUID.fromString(teamId))
        rows.size() == 2
        rows.every { it.match_id == null && it.dataset_id == datasetId &&
                it.season_id == UUID.fromString(outcome.seasonId) &&
                it.rating_format == "IMPORT_ORDINARY" && it.rating_eligible &&
                it.played_time_policy == "CLIENT_OFFSET_V1" && it.played_zone == "+01:00" }
        rows*.source_row == [1, 2]
        rows*.import_label == ["Matchday 1", "Matchday 2"]
        rows[0].played_at.toInstant() == java.time.Instant.parse("2026-03-01T17:00:00Z")
        and: "the ledger holds the audit row once (per submission)"
        jdbc.queryForObject("SELECT count(*) FROM import_batches WHERE team_id = ?",
                Integer, UUID.fromString(teamId)) == 1
        jdbc.queryForObject("SELECT game_count FROM import_batches", Integer) == 2
        and: "the members are unchanged (no historical profile needed)"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 4
        members.size() == 3
    }

    def "exact-name resolution: members first, unknown names become historical profiles (BV-008)"() {
        given: "a team with an imported member and a batch mixing member + unknown names"
        def teamId = teamIdOf(ADMIN, "FC Resolve")
        def nick = importPlayers(ADMIN, teamId, ["Nick F"])[0]

        when:
        def outcome = importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick F"], ["Old Timer"])]])
        then:
        outcome.importedResults == 1
        outcome.historicalPlayers == 1
        def sides = jdbc.queryForList("SELECT s.profile_id, s.full_name, r.match_id, r.dataset_id "
                + "FROM result_sides s JOIN match_results r ON r.id = s.result_id")
        def nickSide = sides.find { it.full_name == "Nick F" }
        nickSide.profile_id == UUID.fromString(nick.profileId as String)
        def timerSide = sides.find { it.full_name == "Old Timer" }
        timerSide.profile_id != null
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE id = ? AND account_id IS NULL "
                + "AND claim_token_hash IS NULL AND phone IS NULL",
                Integer, timerSide.profile_id) == 1
        jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer) == 2
        and: "the stats attach to both (the seeded resolved roster)"
        def board = leaderboard(ADMIN, teamId)
        def nickRow = board.fullList.find { it.profileId == nick.profileId as String }
        nickRow.games == 1 && nickRow.points == 3
        board.fullList.find { it.profileId == timerSide.profile_id.toString() }.games == 1
    }

    def "two current members sharing a name make the whole batch ambiguous (BV-009)"() {
        given: "a team with two same-named members (added one by one, which does not check names)"
        def teamId = teamIdOf(ADMIN, "FC Ambiguous")
        (1..2).each {
            mvc.perform(post("/api/teams/" + teamId + "/members").with(JwtSupport.account(ADMIN))
                    .contentType("application/json")
                    .content('{"fullName":"Dup Name","phone":"+4855555555' + it + '"}'))
                    .andExpect(status().isCreated())
        }

        when:
        def failure = importMatch(ADMIN, teamId, [games: [
                game(1, ["Dup Name"], ["Nick F"])]], 409)

        then:
        failure.title == "IMPORT_NAME_CONFLICT"
        failure.detail.contains("Dup Name")
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM import_batches", Integer) == 0
    }

    def "tournament rows reject the WHOLE batch, naming the rows (BV-010)"() {
        given:
        def teamId = teamIdOf(ADMIN, "FC Tournament")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K"])

        when:
        def failure = importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick F"], ["Aris K"]),
                game(2, ["Nick F"], ["Aris K"], [tournament: true]),
                game(3, ["Nick F"], ["Aris K"], [tournament: true])]], 400)

        then:
        failure.title == "IMPORT_TOURNAMENT_UNSUPPORTED"
        failure.detail.contains("2") && failure.detail.contains("3")
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM import_batches", Integer) == 0
    }

    def "a re-pasted batch surfaces the kick-off warning; SKIP resolves to the no-op outcome (BV-011)"() {
        given: "a first import and its storage snapshot"
        def teamId = teamIdOf(ADMIN, "FC Idempotent")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K", "Rios P"])
        def games = [game(1, ["Nick F"], ["Aris K"]), game(2, ["Rios P"], ["Nick F"], [scoreA: 0, scoreB: 2])]
        importMatch(ADMIN, teamId, [games: games])
        def before = snapshot()

        when: "the identical payload again (hash identity is retired — the warning applies)"
        def repeat = importMatch(ADMIN, teamId, [games: games], 409)

        then: "the duplicates payload lists BOTH entries with the EXISTING rows' data"
        repeat.title == "IMPORT_KICKOFF_CONFLICT"
        repeat.kickOffConflicts*.label as Set == ["Matchday 1", "Matchday 2"] as Set
        repeat.kickOffConflicts.every { it.scoreA == 3 || it.scoreA == 0 }
        snapshot().findAll { it.key != "batches" } == before.findAll { it.key != "batches" }

        when: "the confirmed SKIP re-submit"
        def skipped = importMatch(ADMIN, teamId, [games: games, kickOffAction: "SKIP"])

        then: "the no-op outcome: zero counts, storage identical (the audit row is the ONE expected write)"
        skipped.importedResults == 0
        skipped.replacedResults == 0
        skipped.historicalPlayers == 0
        skipped.seasonId == null
        and: "every fact table is unchanged; only the new audit row was recorded"
        snapshot().findAll { it.key != "batches" } == before.findAll { it.key != "batches" }
        jdbc.queryForObject("SELECT count(*) FROM import_batches WHERE team_id = ?",
                Integer, UUID.fromString(teamId)) == 2
    }

    def "a DIFFERENT batch containing an already-imported kick-off surfaces the warning (BV-012)"() {
        given: "one imported game"
        def teamId = teamIdOf(ADMIN, "FC Duplicate")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K"])
        importMatch(ADMIN, teamId, [games: [game(1, ["Nick F"], ["Aris K"])]])
        def before = snapshot()

        when: "a new batch: one genuinely new game + the same kick-off reformatted"
        def failure = importMatch(ADMIN, teamId, [games: [
                game(2, ["Nick F"], ["Aris K"], [kickOff: "2026-03-02T18:00:00+01:00", scoreA: 0, scoreB: 0]),
                game(1, ["Nick F"], ["Aris K"], [label: "Replayed", guestsA: 1])]], 409)

        then: "the warning lists the existing row (kick-off + label + score), not the new one"
        failure.title == "IMPORT_KICKOFF_CONFLICT"
        failure.kickOffConflicts.size() == 1
        failure.kickOffConflicts[0].label == "Matchday 1"
        failure.kickOffConflicts[0].scoreA == 3
        snapshot() == before
    }

    def "concurrent imports for one team serialize — the loser is an honest 409 (BV-013)"() {
        given: "a team and a latch-coordinated pair of identical submissions"
        def teamId = teamIdOf(ADMIN, "FC Race")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K"])
        def payload = [games: [game(1, ["Nick F"], ["Aris K"]), game(2, ["Nick F"], ["Aris K"], [scoreA: 0, scoreB: 2])]]
        def ready = new CountDownLatch(2)
        def pool = Executors.newFixedThreadPool(2)
        def payload_ = payload
        def submit = {
            ready.countDown()
            if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("requests did not overlap")
            mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                    .with(JwtSupport.account(ADMIN))
                    .contentType("application/json")
                    .content(json.writeValueAsBytes(payload_))).andReturn().response
        }

        when:
        def results = [pool.submit(submit as Callable), pool.submit(submit as Callable)]
                .collect { it.get(20, TimeUnit.SECONDS) }

        then: "exactly one success; the loser hits the per-team import lock"
        results*.status.sort() == [200, 409]
        def winner = results.find { it.status == 200 }
        json.readValue(winner.contentAsByteArray, Map).importedResults == 2
        def loser = json.readValue(results.find { it.status == 409 }.contentAsByteArray, Map)
        loser.title == "IMPORT_IN_PROGRESS"
        and: "no partial state: one audit row, two results, one revision advance"
        jdbc.queryForObject("SELECT count(*) FROM import_batches", Integer) == 1
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 2
        jdbc.queryForObject("SELECT revision FROM match_result_rating_revision", Long) == 1
        jdbc.queryForObject("SELECT result_revision FROM player_rating_publication", Long) == 1

        cleanup:
        pool.shutdownNow()
    }

    def "confirmed REPLACE overwrites the existing rows in place and re-runs the projections (BV-030)"() {
        given: "a first import: Nick+Aris beat Rios+Bek 3:1 with an unknown fifth player"
        def teamId = teamIdOf(ADMIN, "FC Replace")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K", "Rios P"])
        importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick F"], ["Rios P"]),
                game(2, ["Nick F", "Aris K"], ["Rios P", "Bek Unknown"], [scoreA: 3, scoreB: 1])]])
        def original = jdbc.queryForList(
                "SELECT id, dataset_id, source_row, season_id, created_at FROM match_results ORDER BY source_row")

        when: "the same kick-offs re-submitted with NEW content + kickOffAction REPLACE"
        def replaced = importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick F"], ["Rios P"], [label: "Replayed MD1", scoreA: 2, scoreB: 2]),
                game(2, ["Nick F", "Aris K"], ["Rios P", "Bek Unknown"],
                        [label: "Replayed MD2", scoreA: 0, scoreB: 2, guestsA: 1])],
                kickOffAction: "REPLACE"])

        then: "the response counts the replaced rows; the sides re-resolved (Bek kept, no duplicate)"
        replaced.replacedResults == 2
        replaced.importedResults == 0
        replaced.historicalPlayers == 0
        replaced.seasonId == original[0].season_id.toString()
        and: "row identity + season stamp PRESERVED (in-place update, not delete+insert)"
        def rows = jdbc.queryForList("SELECT * FROM match_results ORDER BY source_row")
        rows*.id == original*.id
        rows*.dataset_id == original*.dataset_id
        rows*.source_row == original*.source_row
        rows*.season_id == original*.season_id
        rows*.created_at == original*.created_at
        and: "the CONTENT is overwritten (score, label, guests, played time)"
        rows[0].import_label == "Replayed MD1"
        [rows[0].score_a, rows[0].score_b] == [2, 2]
        [rows[1].score_a, rows[1].score_b] == [0, 2]
        rows[1].guests_a == 1
        and: "the leaderboard/ratings recomputed from the replaced values"
        def board = leaderboard(ADMIN, teamId)
        board.fullList.findAll { it.games > 0 }.collectEntries { [(it.fullName):
                [it.games, it.points]] } == ["Nick F": [2, 1], "Aris K": [1, 0],
                                             "Rios P": [2, 4], "Bek Unknown": [1, 3]]
        and: "two audit rows — one per submission; sides match the re-resolved names"
        jdbc.queryForObject("SELECT count(*) FROM import_batches", Integer) == 2
        jdbc.queryForList("SELECT full_name FROM result_sides WHERE result_id = ? ORDER BY side, full_name",
                String, rows[1].id) as Set == ["Aris K", "Bek Unknown", "Nick F", "Rios P"] as Set
    }

    def "a kick-off colliding with an APP (Match-row) game is SKIP-ONLY — never replaced (BV-012)"() {
        given: "an app-recorded result at the colliding kick-off (seeded at the data edge)"
        def teamId = teamIdOf(ADMIN, "FC AppCollision")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K"])
        def firstImport = importMatch(ADMIN, teamId, [games: [game(3, ["Nick F"], ["Aris K"])]])
        def appKickOff = "2026-03-01T17:00:00Z"
        seedAppResult(teamId, firstImport.seasonId, appKickOff)
        def before = snapshot()

        when: "a batch whose kick-off instant collides with the APP row"
        def outcome = importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick F"], ["Aris K"], [kickOff: appKickOff, scoreA: 9, scoreB: 0])],
                kickOffAction: "REPLACE"])

        then: "the app row is untouched and nothing was imported (skip-only, even under REPLACE)"
        outcome.importedResults == 0
        outcome.replacedResults == 0
        snapshot().findAll { it.key != "batches" } == before.findAll { it.key != "batches" }
        and: "no warning is offered for app rows — there is no choice to make"
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE team_id = ? AND match_id IS NOT NULL",
                Integer, UUID.fromString(teamId)) == 1
    }

    def "importing across a season boundary stamps the THEN-open season (BV-014)"() {
        given: "a season-1 import followed by a season end"
        def teamId = teamIdOf(ADMIN, "FC Seasons")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K"])
        def first = importMatch(ADMIN, teamId, [games: [game(1, ["Nick F"], ["Aris K"])]])
        mvc.perform(post("/api/teams/" + teamId + "/seasons/end").with(JwtSupport.account(ADMIN)))
                .andExpect(status().isOk())

        when:
        def second = importMatch(ADMIN, teamId, [games: [game(5, ["Nick F"], ["Aris K"], [scoreA: 1, scoreB: 0])]])

        then: "the new rows carry the Season-2 identity; the earlier rows stay in Season 1"
        def seasons = jdbc.queryForList("SELECT id, sequence FROM seasons ORDER BY sequence")
        seasons*.sequence == [1, 2]
        second.seasonId == seasons[1].id.toString()
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE season_id = ?",
                Integer, UUID.fromString(first.seasonId)) == 1
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE season_id = ?",
                Integer, UUID.fromString(second.seasonId)) == 1
        and: "the history read shows both seasons' rows (BV-017 widening)"
        def history = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account(ADMIN))).andExpect(status().isOk())
                .andReturn().response.contentAsString)
        history.size() == 2
        history.find { it.get("label").textValue() == "Matchday 5" }.get("seasonSequence").intValue() == 2
    }

    def "invalid rows reject the whole batch naming the row/field — nothing written (BV-015)"() {
        given:
        def teamId = teamIdOf(ADMIN, "FC Invalid")
        importPlayers(ADMIN, teamId, ["Nick F", "Aris K"])
        def good = game(1, ["Nick F"], ["Aris K"])

        when: "each invalid variant rides after a valid row"
        def failures = [
                [label: "bad kick-off", games: [good, game(2, ["Nick F"], ["Aris K"], [kickOff: "not-a-date"])]],
                [games: [good, game(2, ["Nick F"], ["Aris K"], [scoreB: -1])]],
                [games: [good, game(2, ["Nick F"], [])]],
                [games: [good, game(2, ["Nick F"], ["   "])]],
                [games: [good, game(2, ["Nick F"], ["Aris K"], [guestsA: -2])]],
        ].collect { importMatch(ADMIN, teamId, it, 400) }

        then: "each failure names the failing row and nothing is ever written"
        failures.every { it.title == "VALIDATION_FAILED" }
        failures.every { it.detail.contains("Row 2") }
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM import_batches", Integer) == 0
        and: "the byte bound is guarded at the web layer"
        def huge = post("/api/teams/" + teamId + "/matches/import").with(JwtSupport.account(ADMIN))
                .contentType("application/json").content('{"games":[' + ("x" * 3000) + ']}')
        mvc.perform(huge).andReturn().response.status == 400
    }

    def "explicit guests are preserved and min-padding balancing applies (BV-016)"() {
        given: "a batch with uneven named sides and an explicit guest on side A"
        def teamId = teamIdOf(ADMIN, "FC Guests")
        importPlayers(ADMIN, teamId, ["One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine"])

        when:
        def outcome = importMatch(ADMIN, teamId, [games: [
                [label: "Uneven", kickOff: "2026-04-02T19:30:00+02:00", scoreA: 4, scoreB: 4,
                 sideA: ["One", "Two", "Three", "Four"], sideB: ["Five", "Six", "Seven", "Eight", "Nine"],
                 guestsA: 1, guestsB: 0]]])

        then:
        outcome.importedResults == 1 && outcome.historicalPlayers == 0
        def row = jdbc.queryForMap("SELECT guests_a, guests_b, played_at, played_zone, "
                + "played_time_policy, rating_eligible FROM match_results")
        row.guests_a == 1 && row.guests_b == 0
        row.played_time_policy == "CLIENT_OFFSET_V1" && row.rating_eligible
        and: "the guest created no profile or account"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 10
        jdbc.queryForObject("SELECT count(*) FROM accounts", Integer) == 1
        and: "the rating fact carries the preserved (already balanced) guest slots"
        assert awaitReaction(10_000) {
            def page = ratingFacts.pageAfter(null, null, 10)
            page.size() == 1 && page[0].guestsA() == 1L && page[0].guestsB() == 0L && page[0].eligible()
        }
    }

    def "standings and ratings match independently computed expectations; revision +1 per batch (BV-019)"() {
        given: "four imported members and a three-game batch with computable totals"
        def teamId = teamIdOf(ADMIN, "FC Projections")
        importPlayers(ADMIN, teamId, ["Nick", "Rios", "Kaz", "Bek"])
        long baselineRevision = jdbc.queryForObject("SELECT revision FROM player_rating_publication", Long)
        // G1: Nick+Rios beat Kaz+Bek 3:1 · G2: draw 2:2 (Nick+Kaz vs Rios+Bek) ·
        // G3: Nick+Rios beat Kaz+Bek 2:0 (sides swapped into side B).
        def expected = ["Nick": [3, 2, 1, 0, 7], "Rios": [3, 2, 1, 0, 7],
                        "Kaz": [3, 0, 1, 2, 1], "Bek": [3, 0, 1, 2, 1]]

        when:
        def outcome = importMatch(ADMIN, teamId, [games: [
                game(1, ["Nick", "Rios"], ["Kaz", "Bek"]),
                game(2, ["Nick", "Kaz"], ["Rios", "Bek"], [scoreA: 2, scoreB: 2]),
                game(3, ["Kaz", "Bek"], ["Nick", "Rios"], [scoreA: 0, scoreB: 2])]])
        and: "the asynchronous rating replay settles"
        def ratingsSettled = awaitReaction(10_000) {
            jdbc.queryForObject("SELECT revision FROM player_rating_publication", Long) == baselineRevision + 1
        }

        then: "the season standings and career totals equal the independent derivation"
        def board = leaderboard(ADMIN, teamId)
        board.seasonSequence == 1
        board.fullList.findAll { it.games > 0 }.collectEntries { [(it.fullName):
                [it.games, it.wins, it.draws, it.losses, it.points]] } == expected
        jdbc.queryForList("SELECT full_name, games, wins, draws, losses, points FROM career_stats")
                .collectEntries { [(it.full_name): [it.games, it.wins, it.draws, it.losses, it.points]] } == expected
        and: "one rating source revision per batch; no per-result events"
        ratingsSettled
        jdbc.queryForObject("SELECT result_revision FROM player_rating_publication", Long) == 1
        jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        and: "every imported row is rating-eligible (resolved offset kick-offs)"
        def rated = jdbc.queryForObject("""
                SELECT count(*) FROM player_ratings r JOIN player_profiles p ON r.profile_id = p.id
                WHERE p.full_name = 'Rios' AND r.rated_appearances = 3""", Integer)
        rated == 2
    }

    def "the old operator-file import is gone end to end (BV-022)"() {
        given: "a booted application with the new machinery"
        def teamId = teamIdOf(ADMIN, "FC Gone")

        expect: "the old route no longer exists"
        mvc.perform(post("/api/teams/" + teamId + "/legacy-import").with(JwtSupport.account(ADMIN)))
                .andReturn().response.status == 404
        and: "no ledger residue and the new batch table exists"
        jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name = 'legacy_imports'",
                Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM information_schema.tables WHERE table_name = 'import_batches'",
                Integer) == 1
    }
}
