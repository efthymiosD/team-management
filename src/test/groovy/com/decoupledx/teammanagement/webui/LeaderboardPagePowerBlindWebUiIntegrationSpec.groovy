package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * BV-134 (THIN): with the flag OFF the leaderboard PAGE renders the column
 * STRUCTURE only — no power numbers for members and team admins; a platform
 * admin still sees the values (payload bypass). Invariant-level only.
 */
@TestPropertySource(properties = ["app.features.power-score-visible=false"])
@AutoConfigureMockMvc
class LeaderboardPagePowerBlindWebUiIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    def cleanup() {
        truncate("player_preferred_positions", "player_profiles", "team_memberships",
                "team_invites", "teams")
    }

    def "test_BV-134 the flag-OFF leaderboard page keeps the column structure without any power number"() {
        given: "a played-and-recorded match through the supported path"
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"name":"FC Blind Table"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def teamId = json.readTree(body).get("teamId").textValue()
        (1..10).each {
            def invite = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/invites")
                    .with(JwtSupport.account("admin-1")))
                    .andExpect(status().isCreated()).andReturn().response.contentAsString)
            mvc.perform(post("/api/teams/" + teamId + "/join/"
                    + invite.get("rawToken").textValue())
                    .with(JwtSupport.account("member-" + it)))
                    .andExpect(status().isCreated())
        }
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-01T12:00:00Z","durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        (1..10).each {
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("member-" + it)))
                    .andExpect(status().isCreated())
        }
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T18:00:00Z"),
                        java.time.ZoneOffset.UTC),
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T17:00:00Z"),
                        java.time.ZoneOffset.UTC), UUID.fromString(matchId))
        closeJobs.runDue()
        def voters = (1..10).collect { index ->
            json.readTree(mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account("member-" + index)))
                    .andExpect(status().isOk()).andReturn().response.contentAsString)
                    .get("members").find { it.get("mine").booleanValue() }.get("profileId").textValue()
        }
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":3,"scoreB":1,"sideA":["' + voters.take(5).join('","') + '"],'
                        + '"sideB":["' + voters.drop(5).join('","') + '"]}'))
                .andExpect(status().isCreated())

        when:
        def member = mvc.perform(get("/teams/" + teamId + "/leaderboard")
                .with(JwtSupport.account("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        def admin = mvc.perform(get("/teams/" + teamId + "/leaderboard")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        def platform = mvc.perform(get("/teams/" + teamId + "/leaderboard")
                .with(JwtSupport.admin("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString

        then: "the column structure stays with the em-dash cells and NO power numbers"
        [member, admin].every { html ->
            html.contains("<th scope=\"col\" class=\"num\">Power</th>")
            html.contains('>—</td>')
            !(html =~ /<td\b[^>]*class="[^"]*\blb-power\b[^"]*"[^>]*>\d+<\/td>/).find()
        }
        and: "the platform-admin bypass still shows the values on the page"
        (platform =~ /<td\b[^>]*class="[^"]*\blb-power\b[^"]*"[^>]*>\d+<\/td>/).find()

        and: "the same flag also redacts history power without hiding the squads"
        def history = "/teams/${teamId}/history"
        def memberHistory = mvc.perform(get(history).with(JwtSupport.account("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        def platformHistory = mvc.perform(get(history).with(JwtSupport.admin("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        memberHistory.contains("Side A") && memberHistory.contains("Side B")
        !memberHistory.contains("Total power")
        platformHistory.contains("Total power")
    }
}
