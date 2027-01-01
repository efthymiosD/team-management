package com.decoupledx.teammanagement.ranking

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: parallel result recordings
 * serialize on the lazily created open-season row (the guarded insert
 * resolves the first-Season race), so exactly one 201 lands and the losers
 * get the honest 409; parallel score edits are version-guarded — one 200,
 * one RESULT_EDIT_CONFLICT 409.
 */
@AutoConfigureMockMvc
class ResultConcurrencySpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    // --- fixtures ----------------------------------------------------------

    String teamIdOf(String adminAccount, String name) {
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("teamId").textValue()
    }

    List<String> seedOptIns(String adminAccount, String teamId, String matchId, int count) {
        (1..count).collect { i ->
            def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                    .with(JwtSupport.account(adminAccount))
                    .contentType("application/json")
                    .content('{"fullName":"Player ' + i + '","preferredPositions":["GK"],"phone":"+486000000' + i + '"}'))
                    .andExpect(status().isCreated())
                    .andReturn().response.contentAsString
            def profileId = json.readTree(body).get("profileId").textValue()
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, ?)", UUID.fromString(matchId), UUID.fromString(profileId),
                    OffsetDateTime.ofInstant(Instant.parse("2026-08-28T1" + (i - 1) + ":00:00Z"),
                            ZoneOffset.UTC))
            profileId
        }
    }

    String createdMatchId(String adminAccount, String teamId) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:30:00Z","durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    void kickOff(String matchId) {
jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ?, "
                + "status = 'CONFIRMED', ballot_state = 'CLOSED', confirmed_at = ?, "
                + "confirmation_source = 'AUTO', confirmed_size = 10 WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-29T18:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        def teamId = jdbc.queryForObject(
                "SELECT team_id::text FROM matches WHERE id = ?", String, UUID.fromString(matchId))
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
    }

    def record(String account, String teamId, String matchId, String body) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(body))
    }

    int rows(String table, String where, Object... params) {
        jdbc.queryForObject("SELECT count(*) FROM " + table + where, Integer.class, params)
    }

    /** Runs the given closures in parallel threads released together. */
    List<Integer> race(List<Callable<Integer>> workers) {
        ExecutorService pool = Executors.newFixedThreadPool(workers.size())
        CountDownLatch start = new CountDownLatch(1)
        try {
            List<Future<Integer>> futures = workers.collect { job ->
                pool.submit({
                    start.await()
                    job.call()
                } as Callable<Integer>)
            }
            start.countDown()
            futures.collect { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    // --- scenarios ---------------------------------------------------------

    def "a second recording attempt is an honest 409 (BV-007)"() {
        given: "a kicked-off match with a recorded result"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        def body = '{"scoreA":3,"scoreB":1,"sideA":["' + optIns[0] + '"],"sideB":["' + optIns[1] + '"]}'
        record("admin-1", teamId, matchId, body).andExpect(status().isCreated())
        expect:
        record("admin-1", teamId, matchId, body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("RESULT_ALREADY_RECORDED"))
        rows("match_results", "") == 1
    }

    def "parallel identical recordings: exactly one 201, honest 409s, one row (BV-007)"() {
        given: "a kicked-off match, NO season yet — the lazy Season 1 creation races too"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        def body = '{"scoreA":2,"scoreB":2,"sideA":["' + optIns[0] + '"],"sideB":["' + optIns[1] + '"]}'
        when: "six identical recordings race"
        List<Integer> statuses = race((1..6).collect { i ->
            { -> record("admin-1", teamId, matchId, body).andReturn().response.status
            } as Callable<Integer> })
        then: "exactly one write lands; every loser gets the honest conflict"
        statuses.count(201) == 1
        statuses.count(409) == 5
        statuses.findAll { it != 201 && it != 409 }.isEmpty()
        and: "exactly ONE result row, ONE season, and consistent projections"
        rows("match_results", "") == 1
        rows("seasons", " WHERE team_id = ?", UUID.fromString(teamId)) == 1
        rows("result_sides", "") == 2
        and: "the standings derive from the winning event (async window)"
        def derived = awaitReaction(5000) {
            rows("player_stats", " WHERE team_id = ?", UUID.fromString(teamId)) == 2
                    && jdbc.queryForObject(
                            "SELECT count(*) FROM player_stats WHERE team_id = ? AND draws = 1",
                            Integer.class, UUID.fromString(teamId)) == 2
        }
        derived
    }

    def "parallel score edits with the same base version: one wins, one gets RESULT_EDIT_CONFLICT (BV-008)"() {
        given: "a recorded result at version 0"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        def sides = '"sideA":["' + optIns[0] + '"],"sideB":["' + optIns[1] + '"]'
        record("admin-1", teamId, matchId, '{"scoreA":3,"scoreB":1,' + sides + '}')
                .andExpect(status().isCreated())
        when: "two edits based on version 0 race"
        List<Integer> statuses = race([
                { -> mvc.perform(put("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                        .with(JwtSupport.account("admin-1"))
                        .contentType("application/json")
                        .content('{"scoreA":1,"scoreB":0,"version":0}'))
                        .andReturn().response.status } as Callable<Integer>,
                { -> mvc.perform(put("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                        .with(JwtSupport.account("admin-1"))
                        .contentType("application/json")
                        .content('{"scoreA":0,"scoreB":5,"version":0}'))
                        .andReturn().response.status } as Callable<Integer>])
        then: "exactly one edit lands; the other is the honest edit conflict"
        statuses.count(200) == 1
        statuses.count(409) == 1
        and: "the row carries version 1 and its projection matches the winning scores"
        (jdbc.queryForObject("SELECT score_a FROM match_results", Integer.class)
                + jdbc.queryForObject("SELECT score_b FROM match_results", Integer.class)) in [1, 5]
        jdbc.queryForObject("SELECT version FROM match_results", Long.class) == 1L
        and: "the standings reflect the winning edit (async window)"
        awaitReaction(5000) {
            jdbc.queryForObject("SELECT count(*) FROM player_stats WHERE team_id = ?",
                    Integer.class, UUID.fromString(teamId)) == 2
        }
    }
}
