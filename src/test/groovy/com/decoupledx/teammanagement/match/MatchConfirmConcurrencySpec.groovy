package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: two opt-ins racing
 * at size−1 serialize on the match row — the winner lands AND confirms
 * lazily (QUORUM), the loser post-lock sees the confirmation and gets the
 * honest 409. Exactly one row per successful member, state consistent.
 */
@AutoConfigureMockMvc
class MatchConfirmConcurrencySpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "auto-confirm vs concurrent opt-in: one lands + confirms, the loser gets 409"() {
        given: "a size-10 match with nine opt-ins in, window open"
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"name":"FC Dynamo"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def teamId = json.readTree(body).get("teamId").textValue()
        for (account in ["racer-1", "racer-2"]) {
            def invite = mvc.perform(post("/api/teams/" + teamId + "/invites")
                    .with(JwtSupport.account("admin-1")))
                    .andExpect(status().isCreated())
                    .andReturn().response.contentAsString
            mvc.perform(post("/api/teams/" + teamId + "/join/"
                    + json.readTree(invite).get("rawToken").textValue())
                    .with(JwtSupport.account(account)))
                    .andExpect(status().isCreated())
        }
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        seedNineOptIns(teamId, matchId)
        and:
        ExecutorService pool = Executors.newFixedThreadPool(2)
        CountDownLatch start = new CountDownLatch(1)
        def optIn = { String account ->
            start.await()
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account(account))).andReturn().response.status
        }
        Future<Integer> first = pool.submit(optIn.curry("racer-1") as Callable<Integer>)
        Future<Integer> second = pool.submit(optIn.curry("racer-2") as Callable<Integer>)
        when:
        start.countDown()
        int firstStatus = first.get()
        int secondStatus = second.get()
        then: "the quorum boundary is inclusive: the FIRST racer lands and the match\n        confirms; the SECOND racer post-lock sees the confirmation and gets\n        the honest already-confirmed conflict (one 201, one 409 — never a 5xx\n        or a silent loss)"
        [firstStatus, secondStatus].count(201) == 1
        [firstStatus, secondStatus].count(409) == 1
        [firstStatus, secondStatus].every { status -> status in [201, 409] }
        and: "exactly one ballot row per successful member, count == size, confirmed"
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 10
        jdbc.queryForObject(
                "SELECT count(*) FROM match_ballots WHERE match_id = ? AND profile_id IN (?, ?)",
                Integer.class, UUID.fromString(matchId),
                UUID.fromString(myProfileIdOf("racer-1", teamId)),
                UUID.fromString(myProfileIdOf("racer-2", teamId))) == 1
        jdbc.queryForObject(
                "SELECT confirmed_at IS NOT NULL AND confirmation_source = 'QUORUM' "
                + "FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
        cleanup:
        pool.shutdownNow()
    }

    private void seedNineOptIns(String teamId, String matchId) {
        for (int i in 1..9) {
            def profileId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members")
                    .with(JwtSupport.account("admin-1"))
                    .contentType("application/json")
                    .content('{"fullName":"Player ' + i + '","preferredPositions":["GK"],"phone":"+48 600 000 000"}'))
                    .andExpect(status().isCreated())
                    .andReturn().response.contentAsString).get("profileId").textValue()
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, now())",
                    UUID.fromString(matchId), UUID.fromString(profileId))
        }
    }

    private String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }
}
