package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL: the admin team-size
 * change — the unified outcome matrix (window open), the past-close matrix
 * (frozen raise / lower-to-quorum confirm), the lower-bound rejection and
 * the out-of-set precedence.
 */
@AutoConfigureMockMvc
class MatchTeamSizeChangeIntegrationSpec extends PostgresIntegrationSpec {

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

    String registerMember(String adminAccount, String teamId, String fullName) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+48 600 000 000"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("profileId").textValue()
    }

    String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    def changeTeamSize(String account, String teamId, String matchId, int size) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/team-size")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content('{"requiredTeamSize":' + size + '}'))
    }

    def optIn(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
    }

    void seedOptIns(String adminAccount, String teamId, String matchId, int count) {
        for (int i in 1..count) {
            def profileId = registerMember(adminAccount, teamId, "Player " + i)
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, now())",
                    UUID.fromString(matchId), UUID.fromString(profileId))
        }
    }

    void seedConfirmation(String matchId, String source) {
        jdbc.update("UPDATE matches SET confirmed_at = now(), confirmation_source = ? "
                + "WHERE id = ?", source, UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "a raise on a confirmed match reopens voting"() {
        given: "a confirmed size-10 match with all ten opt-ins in, window open"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, matchId, 10)
        seedConfirmation(matchId, "QUORUM")

        expect:
        changeTeamSize("admin-1", teamId, matchId, 12)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.requiredTeamSize').value(12))
                .andExpect(jsonPath('$.confirmed').value(false))
                .andExpect(jsonPath('$.votingOpen').value(true))
        jdbc.queryForObject("SELECT required_team_size = 12 AND confirmed_at IS NULL "
                + "FROM matches WHERE id = ?", Boolean.class, UUID.fromString(matchId))
        and: "members can opt in again"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.participantCount').value(11))
                .andExpect(jsonPath('$.confirmed').value(false))
    }

    def "lowering to the opt-in count confirms; lowering above it reopens"() {
        given: "an unconfirmed size-12 match with ten opt-ins in, window open"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":12,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, matchId, 10)

        expect: "the lower to exactly the opt-in count confirms (quorum)"
        changeTeamSize("admin-1", teamId, matchId, 10)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.requiredTeamSize').value(10))
                .andExpect(jsonPath('$.confirmed').value(true))
                .andExpect(jsonPath('$.confirmationSource').value("QUORUM"))
        and: "a lower ABOVE the opt-in count (18 → 12, optIns 10) reopens a confirmed match"
        def confirmedMatchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":18,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, confirmedMatchId, 10)
        seedConfirmation(confirmedMatchId, "QUORUM")
        changeTeamSize("admin-1", teamId, confirmedMatchId, 12)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.requiredTeamSize').value(12))
                .andExpect(jsonPath('$.confirmed').value(false))
                .andExpect(jsonPath('$.votingOpen').value(true))
        jdbc.queryForObject("SELECT confirmed_at IS NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(confirmedMatchId))
    }

    def "past-close: a raise keeps the frozen state; a lower-to-quorum confirms"() {
        given: "a past-close unconfirmed match with ten opt-ins in, pre-kick-off"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T16:00:00Z","closesPreset":"TWENTY_FOUR_HOURS","requiredTeamSize":10,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, matchId, 10)

        expect: "the raise leaves the frozen state untouched"
        changeTeamSize("admin-1", teamId, matchId, 15)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.requiredTeamSize').value(15))
                .andExpect(jsonPath('$.votingOpen').value(false))
                .andExpect(jsonPath('$.confirmed').value(false))
        and: "ballot attempts stay rejected (frozen)"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("VOTING_CLOSED"))
        and: "the lower to the opt-in count AUTO-CONFIRMS, source QUORUM"
        changeTeamSize("admin-1", teamId, matchId, 10)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.requiredTeamSize').value(10))
                .andExpect(jsonPath('$.confirmed').value(true))
                .andExpect(jsonPath('$.confirmationSource').value("QUORUM"))
        jdbc.queryForObject("SELECT confirmed_at IS NOT NULL AND confirmation_source = 'QUORUM' "
                + "FROM matches WHERE id = ?", Boolean.class, UUID.fromString(matchId))
    }

    def "lowering below the opt-in count is rejected; the state is untouched"() {
        given: "a size-12 match with twelve opt-ins in, window open"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":12,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, matchId, 12)

        when: "an out-of-set target that would also be below the opt-ins"
        changeTeamSize("admin-1", teamId, matchId, 9)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_TEAM_SIZE_INVALID"))
        then: "the size validation precedes the lower bound (both rules hold)"

        when: "an in-set target below the opt-in count"
        changeTeamSize("admin-1", teamId, matchId, 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_TEAM_SIZE_BELOW_OPTINS"))
        then:

        then: "the stored size, the confirmation state and the ballots are untouched"
        jdbc.queryForObject("SELECT required_team_size = 12 AND confirmed_at IS NULL "
                + "FROM matches WHERE id = ?", Boolean.class, UUID.fromString(matchId))
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 12
    }

    def "size changes are admin-only"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        expect:
        changeTeamSize("member-1", teamId, matchId, 12)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
    }
}
