package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL: participation voting —
 * opt-in/reverse while the window is open, the honest 409s (duplicate, empty
 * reversal, closed window incl. the inclusive close boundary, confirmed
 * match), the non-member 403 and the de-confirm on retraction.
 */
@AutoConfigureMockMvc
class MatchVotingIntegrationSpec extends PostgresIntegrationSpec {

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

    void addMember(String adminAccount, String memberAccount, String teamId) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account(adminAccount)))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def rawToken = json.readTree(body).get("rawToken").textValue()
        mvc.perform(post("/api/teams/" + teamId + "/join/" + rawToken)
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

    def optOut(String account, String teamId, String matchId) {
        mvc.perform(delete("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
    }

    def matchDetail(String account, String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }

    /** Stores the member's ballot as if recorded at the given instant. */
    void seedBallot(String teamId, String matchId, String profileId, Instant votedAt) {
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(profileId),
                OffsetDateTime.ofInstant(votedAt, ZoneOffset.UTC))
    }

    /** Marks the match confirmed (QUORUM or MANUAL) as a direct confirm would. */
    void seedConfirmation(String matchId, String source) {
        jdbc.update("UPDATE matches SET confirmed_at = now(), confirmation_source = ? "
                + "WHERE id = ?", source, UUID.fromString(matchId))
    }

    int ballotCount() {
        jdbc.queryForObject("SELECT count(*) FROM match_ballots", Integer.class)
    }

    // --- scenarios ---------------------------------------------------------

    def "a member opts in while voting is open"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def viewerProfileId = myProfileIdOf("member-1", teamId)

        expect: "the opt-in lands with the post-mutation view"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.myBallot').value(true))
                .andExpect(jsonPath('$.participantCount').value(1))
                .andExpect(jsonPath('$.votingOpen').value(true))
                .andExpect(jsonPath('$.confirmed').value(false))
        and: "the ballot is persisted with the clock instant as voted_at"
        ballotCount() == 1
        jdbc.queryForObject(
                "SELECT voted_at FROM match_ballots WHERE profile_id = ?",
                OffsetDateTime.class, UUID.fromString(viewerProfileId))
                .toInstant() == Instant.parse("2026-09-01T10:00:00Z")
        and: "the listing shows the same live state"
        def listed = matchDetail("member-1", teamId, matchId)
        listed.get("myBallot").booleanValue()
        listed.get("participantCount").intValue() == 1
    }

    def "a member reverses their opt-in while voting is open"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())

        when:
        optOut("member-1", teamId, matchId)
                .andExpect(status().isNoContent())
        then:
        def match = matchDetail("member-1", teamId, matchId)
        !match.get("myBallot").booleanValue()
        match.get("participantCount").intValue() == 0
        !match.get("confirmed").booleanValue()
        ballotCount() == 0
    }

    def "duplicate opt-ins and empty reversals are honest 409s, never silent"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "member-2", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())

        expect: "the second opt-in without a reversal is the honest conflict"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("BALLOT_ALREADY_RECORDED"))
        and: "the ballot is unchanged"
        ballotCount() == 1
        and: "a reversal without a ballot is the honest conflict too"
        optOut("member-2", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("NO_BALLOT_RECORDED"))
        and: "an unknown match is a 404, also on the ballot endpoints"
        optIn("member-1", teamId, UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("MATCH_NOT_FOUND"))
    }

    def "a non-member cannot record or reverse a ballot"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        expect:
        optIn("outsider-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        optOut("outsider-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "nothing was recorded"
        ballotCount() == 0
    }

    def "at/after the close the ballots are frozen in every state"() {
        given: "a match whose window closes exactly at the fixed clock instant"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "member-2", teamId)
        def closedMatchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T16:00:00Z","closesPreset":"TWENTY_FOUR_HOURS","requiredTeamSize":10,"durationMinutes":90}')

        expect: "the close is INCLUSIVE: an opt-in AT the close instant is rejected"
        optIn("member-1", teamId, closedMatchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("VOTING_CLOSED"))
        ballotCount() == 0

        when: "an unconfirmed match past its close with a PRE-CLOSE ballot"
        def viewerProfileId = myProfileIdOf("member-1", teamId)
        seedBallot(teamId, closedMatchId, viewerProfileId, Instant.parse("2026-08-31T09:00:00Z"))
        and: "the retraction is attempted AFTER the close"
        optOut("member-1", teamId, closedMatchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("VOTING_CLOSED"))
        then: "the ballot survives, the match stays unconfirmed"
        ballotCount() == 1
        jdbc.queryForObject(
                "SELECT confirmed_at IS NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(closedMatchId))

        when: "a CONFIRMED match past its close — the frozen state is never undone"
        seedConfirmation(closedMatchId, "QUORUM")
        optOut("member-1", teamId, closedMatchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("VOTING_CLOSED"))
        then:
        jdbc.queryForObject(
                "SELECT confirmed_at IS NOT NULL AND confirmation_source = 'QUORUM' "
                + "FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(closedMatchId))
        ballotCount() == 1
    }

    def "an opt-in on a stored-confirmed match is MATCH_ALREADY_CONFIRMED"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        when: "a QUORUM-confirmed match, window still open"
        seedConfirmation(matchId, "QUORUM")
        optIn("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_ALREADY_CONFIRMED"))
        then:
        ballotCount() == 0

        when: "a MANUALLY confirmed match — the disallowance applies alike"
        seedConfirmationReset(matchId)
        seedConfirmation(matchId, "MANUAL")
        optIn("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_ALREADY_CONFIRMED"))
        then: "nothing was recorded"
        ballotCount() == 0
    }

    def "opting out of a confirmed match de-confirms it and reopens voting"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "member-2", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        seedConfirmation(matchId, "QUORUM")

        when: "the retraction on the CONFIRMED match (window still open)"
        optOut("member-1", teamId, matchId)
                .andExpect(status().isNoContent())
        then: "the match de-confirmed and the count decremented"
        def match = matchDetail("member-1", teamId, matchId)
        !match.get("confirmed").booleanValue()
        match.get("confirmationSource").isNull()
        match.get("participantCount").intValue() == 0
        jdbc.queryForObject(
                "SELECT confirmed_at IS NULL AND confirmation_source IS NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
        and: "voting reopens: a fresh member can opt in again"
        optIn("member-2", teamId, matchId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.myBallot').value(true))
                .andExpect(jsonPath('$.participantCount').value(1))
    }

    // --- helpers -----------------------------------------------------------

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    void seedConfirmationReset(String matchId) {
        jdbc.update("UPDATE matches SET confirmed_at = NULL, confirmation_source = NULL "
                + "WHERE id = ?", UUID.fromString(matchId))
    }
}
