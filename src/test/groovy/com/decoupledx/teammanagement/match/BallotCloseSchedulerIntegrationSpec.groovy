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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box integration over real PostgreSQL: the consolidated ballot-close
 * worker (driven through its job port — the scheduler tick is pinned away).
 * The ballot closes at the close time REGARDLESS of count; a SOFT_LOCKED
 * ballot auto-confirms (source AUTO, largest met preset) while an OPEN one
 * never does; unconfirmed matches auto-cancel at start.
 */
@AutoConfigureMockMvc
class BallotCloseSchedulerIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "match_ballot_closes",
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

    def matchDetail(String account, String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }

    static String matchBody(String start) {
        '{"startsAt":"' + start + '","durationMinutes":90}'
    }

    /** Time shift ONLY (never business state): moves the close behind the clock. */
    void shiftMatch(String matchId, String startsAt, String votingClosesAt) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse(startsAt), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse(votingClosesAt), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "the close time closes the ballot regardless of count; an OPEN ballot never auto-confirms"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                matchBody("2026-09-01T18:00:00Z"))
        (1..3).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")

        when:
        closeJobs.runDue()

        then:
        def detail = matchDetail("admin-1", teamId, matchId)
        detail.get("ballotState").textValue() == "CLOSED"
        detail.get("status").textValue() == "DRAFT"
        detail.get("confirmedSize").isNull()
        and: "the close record captured the roster with the close instant"
        jdbc.queryForObject("SELECT count(*) FROM match_ballot_closes WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 1
        jdbc.queryForObject("SELECT jsonb_array_length(roster) FROM match_ballot_closes WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 3
        and: "the close event is committed"
        awaitReaction(5000) {
            jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        }
    }

    def "a SOFT_LOCKED ballot auto-confirms at close time with the largest met preset"() {
        given: "12 voters — both active presets met (10 and 12)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..12).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                matchBody("2026-09-01T18:00:00Z"))
        (1..12).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")

        when:
        closeJobs.runDue()

        then:
        def detail = matchDetail("admin-1", teamId, matchId)
        detail.get("status").textValue() == "CONFIRMED"
        detail.get("confirmationSource").textValue() == "AUTO"
        detail.get("confirmedSize").intValue() == 12
        detail.get("ballotState").textValue() == "CLOSED"
    }

    def "an unconfirmed match auto-cancels at its start time"() {
        given: "a DRAFT match whose start already passed (the clock shifted)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90}')
        shiftMatch(matchId, "2026-08-31T09:00:00Z", "2026-08-30T09:00:00Z")

        when:
        closeJobs.runDue()

        then:
        def detail = matchDetail("admin-1", teamId, matchId)
        detail.get("status").textValue() == "CANCELLED"
        detail.get("ballotState").textValue() == "CLOSED"
        and: "the kick-off snapshot never materialized for a cancelled match"
        jdbc.queryForObject("SELECT count(*) FROM match_participant_snapshots",
                Integer.class) == 0
    }

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }
}
