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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: parallel admin size
 * changes serialize on the match row — last writer wins the stored size, and
 * the confirmation state stays consistent with that final size vs the
 * opt-in count. No request errors.
 */
@AutoConfigureMockMvc
class MatchSizeChangeConcurrencySpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "parallel size changes serialize: last writer wins, state consistent"() {
        given: "an open size-10 match with two opt-ins in"
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"name":"FC Dynamo"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def teamId = json.readTree(body).get("teamId").textValue()
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        for (int i in 1..2) {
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
        and:
        ExecutorService pool = Executors.newFixedThreadPool(2)
        CountDownLatch start = new CountDownLatch(1)
        def resize = { int size ->
            start.await()
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/team-size")
                    .with(JwtSupport.account("admin-1"))
                    .contentType("application/json")
                    .content('{"requiredTeamSize":' + size + '}')).andReturn().response.status
        }
        Future<Integer> toTwelve = pool.submit(resize.curry(12) as Callable<Integer>)
        Future<Integer> toTen = pool.submit(resize.curry(10) as Callable<Integer>)
        when:
        start.countDown()
        int firstStatus = toTwelve.get()
        int secondStatus = toTen.get()
        then: "both legal admin actions — no errors, no 409s"
        firstStatus == 200
        secondStatus == 200
        and: "the stored size is the last writer's; with two opt-ins below either\n        candidate size, the match stays unconfirmed and the vote open"
        jdbc.queryForObject("SELECT required_team_size FROM matches WHERE id = ?",
                Integer.class, UUID.fromString(matchId)) in [10, 12]
        jdbc.queryForObject(
                "SELECT confirmed_at IS NULL AND confirmation_source IS NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 2
        cleanup:
        pool.shutdownNow()
    }
}
