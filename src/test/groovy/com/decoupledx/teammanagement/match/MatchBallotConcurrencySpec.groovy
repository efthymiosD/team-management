package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.util.concurrent.*

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: N parallel identical opt-ins
 * serialize on the match row's locking read; exactly one wins, the losers
 * surface the honest duplicate-ballot conflict, and exactly one row exists.
 */
@AutoConfigureMockMvc
class MatchBallotConcurrencySpec extends PostgresIntegrationSpec {

    private static final int RACERS = 6

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "parallel identical opt-ins: exactly one 201, honest 409s, one row"() {
        given:
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"name":"FC Dynamo"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def teamId = json.readTree(body).get("teamId").textValue()
        def invite = mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        mvc.perform(post("/api/teams/" + teamId + "/join/"
                + json.readTree(invite).get("rawToken").textValue())
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isCreated())
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        and:
        ExecutorService pool = Executors.newFixedThreadPool(RACERS)
        CountDownLatch start = new CountDownLatch(1)
        def optIn = {
            start.await()
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("member-1"))).andReturn().response.status
        }
        List<Future<Integer>> races = (1..RACERS).collect {
            pool.submit(optIn as Callable<Integer>)
        }
        when:
        start.countDown()
        List<Integer> statuses = races.collect { it.get() }
        then: "exactly one success, every other racer the honest conflict — never a 5xx"
        statuses.count(201) == 1
        statuses.every { status -> status in [201, 409] }
        and: "exactly one ballot row exists for (match, member)"
        jdbc.queryForObject(
                "SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 1
        cleanup:
        pool.shutdownNow()
    }
}
