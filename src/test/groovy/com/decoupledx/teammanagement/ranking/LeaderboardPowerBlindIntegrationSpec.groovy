package com.decoupledx.teammanagement.ranking

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.util.concurrent.atomic.AtomicInteger

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * BV-132: with `app.features.power-score-visible=false` the leaderboard rows
 * are power-blind for local viewers while a platform administrator still
 * receives the column values.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.features.power-score-visible=false")
class LeaderboardPowerBlindIntegrationSpec extends PostgresIntegrationSpec {

    private final AtomicInteger registerSeq = new AtomicInteger()

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "test_BV-132 flag-OFF leaderboard hides row power for local viewers; platform admins still see values"() {
        given: "a team with unrated members"
        def team = createTeam()
        register(team, "Blind Player A")
        register(team, "Blind Player B")

        when:
        def member = json.readValue(send(get("/api/teams/{teamId}/leaderboard", team.id), team.admin), Map)
        def platform = json.readValue(mvc.perform(get("/api/teams/{teamId}/leaderboard", team.id)
                .with(JwtSupport.admin(team.admin)))
                .andExpect(status().isOk()).andReturn().response.contentAsString, Map)

        then:
        member.fullList.every { !it.containsKey("power") }
        member.fullList.size() >= 2
        and: "the platform-admin bypass reaches the leaderboard column"
        platform.fullList.every { it.power == 50 }
    }

    private Map createTeam(String admin = "standings-blind-admin", String name = "Blind team") {
        def created = body(send(post("/api/teams"), admin, [name: name]), 201)
        [id: created.teamId, admin: admin]
    }

    private void register(Map team, String name) {
        body(send(post("/api/teams/{teamId}/members", team.id), team.admin,
                [fullName: name, phone: "+4860000000" + registerSeq.incrementAndGet()]), 201)
    }

    private String send(def request, String actor, Map payload = null) {
        if (payload != null) {
            request.contentType("application/json").content(json.writeValueAsString(payload))
        }
        mvc.perform(request.with(JwtSupport.account(actor))).andReturn().response.contentAsString
    }

    private Map body(String content, int status = 200) {
        json.readValue(content, Map)
    }
}
