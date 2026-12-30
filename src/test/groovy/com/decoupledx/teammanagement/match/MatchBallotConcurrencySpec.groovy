package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box concurrency over real PostgreSQL: parallel identical opt-ins
 * serialize on the match row's locking read (exactly one 201, the losers
 * the honest 409 — both constraint races translate) and the close-time
 * auto-confirm vs a competing manual confirm lets exactly one write win —
 * no 5xx anywhere.
 */
@AutoConfigureMockMvc
class MatchBallotConcurrencySpec extends PostgresIntegrationSpec {

    private static final int RACERS = 6

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots", "match_ballot_closes",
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

    void addMember(String adminAccount, String memberAccount, String teamId) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account(adminAccount)))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        mvc.perform(post("/api/teams/" + teamId + "/join/"
                + json.readTree(body).get("rawToken").textValue())
                .with(JwtSupport.account(memberAccount)))
                .andExpect(status().isCreated())
    }

    String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    def optIn(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
    }

    def confirm(String adminAccount, String teamId, String matchId, String body) {
        def builder = post("/api/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account(adminAccount))
        if (body != null) {
            builder = builder.contentType("application/json").content(body)
        }
        mvc.perform(builder)
    }

    def matchDetail(String account, String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }

    void shiftMatch(String matchId, String startsAt, String votingClosesAt) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse(startsAt), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse(votingClosesAt), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "parallel identical opt-ins: exactly one 201, honest 409s, one row"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')
        and:
        ExecutorService pool = Executors.newFixedThreadPool(RACERS)
        CountDownLatch start = new CountDownLatch(1)
        def optInRace = {
            start.await()
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("member-1"))).andReturn().response.status
        }
        List<Future<Integer>> races = (1..RACERS).collect {
            pool.submit(optInRace as Callable<Integer>)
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

    def "the close-time auto-confirm races a competing manual confirm: exactly one write wins"() {
        given: "a soft-locked match whose close instant is behind the fixed clock"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..11).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90}')
        (1..10).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        // time shift ONLY: the close instant moves behind the clock
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")
        and: "the manual confirm races the close worker's capture"
        ExecutorService pool = Executors.newFixedThreadPool(2)
        CountDownLatch start = new CountDownLatch(1)
        def closeRunner = {
            start.await()
            closeJobs.runDue()
            return 200
        }
        def confirmRunner = {
            start.await()
            confirm("admin-1", teamId, matchId, null).andReturn().response.status
        }
        def closeFuture = pool.submit(closeRunner as Callable<Integer>)
        def confirmFuture = pool.submit(confirmRunner as Callable<Integer>)

        when:
        start.countDown()
        def closeStatus = closeFuture.get()
        def confirmStatus = confirmFuture.get()

        then: "both serialize on the match row lock — the loser is a 409, never a 5xx"
        confirmStatus in [200, 409]
        closeStatus == 200
        def detail = matchDetail("admin-1", teamId, matchId)
        detail.get("status").textValue() == "CONFIRMED"
        detail.get("ballotState").textValue() == "CLOSED"
        jdbc.queryForObject("SELECT count(*) FROM match_ballot_closes WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 1
        cleanup:
        pool.shutdownNow()
    }
}
