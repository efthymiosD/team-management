package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: a confirmed
 * member's retraction races a fresh member's opt-in. Both orderings are
 * valid and honest — the de-confirm wins (match unconfirmed, the opt-in
 * proceeds) or the opt-in wins (it sees the confirmation and gets the
 * honest 409, then the retraction still de-confirms). No lost de-confirm,
 * no half-state, never a 5xx.
 */
@AutoConfigureMockMvc
class MatchDeConfirmConcurrencySpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "de-confirm vs concurrent opt-in: both orderings honest, consistent final state"() {
        given: "a confirmed match: member-1 opted in (seeded confirmation, window open)"
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"name":"FC Dynamo"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def teamId = json.readTree(body).get("teamId").textValue()
        for (account in ["member-1", "member-2"]) {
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
        def member1ProfileId = myProfileIdOf("member-1", teamId)
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, now())",
                UUID.fromString(matchId), UUID.fromString(member1ProfileId))
        jdbc.update("UPDATE matches SET confirmed_at = now(), confirmation_source = 'QUORUM' "
                + "WHERE id = ?", UUID.fromString(matchId))
        and:
        ExecutorService pool = Executors.newFixedThreadPool(2)
        CountDownLatch start = new CountDownLatch(1)
        def optOut = {
            start.await()
            mvc.perform(delete("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("member-1"))).andReturn().response.status
        }
        def optIn = {
            start.await()
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("member-2"))).andReturn().response.status
        }
        Future<Integer> retraction = pool.submit(optOut as Callable<Integer>)
        Future<Integer> joining = pool.submit(optIn as Callable<Integer>)
        when:
        start.countDown()
        int optOutStatus = retraction.get()
        int optInStatus = joining.get()
        then: "both orderings valid: the retraction always succeeds (204); the join\n        either proceeds (de-confirm landed first) or sees the confirmation\n        (honest 409) — never a 5xx, never a silent no-op"
        optOutStatus == 204
        optInStatus in [201, 409]
        and: "the final state is consistent: the retracting member has no ballot,\n        the match is de-confirmed, and member-2's ballot present iff they joined"
        jdbc.queryForObject(
                "SELECT count(*) FROM match_ballots WHERE match_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(matchId),
                UUID.fromString(member1ProfileId)) == 0
        jdbc.queryForObject(
                "SELECT confirmed_at IS NULL AND confirmation_source IS NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
        int ballotsAfter = jdbc.queryForObject(
                "SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId))
        ballotsAfter == (optInStatus == 201 ? 1 : 0)
        cleanup:
        pool.shutdownNow()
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
