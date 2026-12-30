package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL: the membership
 * edges during an open vote — eligibility is the CURRENT roster (a member who
 * joins after creation votes immediately) and a removed member cannot change
 * their ballot, which persists (history survives removal; the removal itself
 * is only permitted once no match is unresolved — the safeguard).
 */
@AutoConfigureMockMvc
class MatchVotingMembershipEdgeSpec extends PostgresIntegrationSpec {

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

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    // --- scenarios ---------------------------------------------------------

    def "a member who joins after creation votes immediately"() {
        given: "a match older than the new member's join"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')
        addMember("admin-1", "late-joiner", teamId)

        expect:
        optIn("late-joiner", teamId, matchId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.myBallot').value(true))
                .andExpect(jsonPath('$.participantCount').value(1))
                .andExpect(jsonPath('$.votingOpen').value(true))
    }

    def "a removed member cannot change their ballot, which persists"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        def removedProfileId = myProfileIdOf("member-1", teamId)
        and: "the match is resolved first — the safeguard blocks removals during an unresolved match"
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())

        when: "the admin removes the opted-in member (hard membership delete)"
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removedProfileId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())
        then: "their ballot mutations are rejected as a non-member"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        optOut("member-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "the opt-in row persists (history survives removal — no tombstone)"
        jdbc.queryForObject(
                "SELECT count(*) FROM match_ballots WHERE match_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(matchId), UUID.fromString(removedProfileId)) == 1
        and: "the other members' view keeps the opt-in in the live count"
        def match = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        match.get("participantCount").intValue() == 1
    }
}
