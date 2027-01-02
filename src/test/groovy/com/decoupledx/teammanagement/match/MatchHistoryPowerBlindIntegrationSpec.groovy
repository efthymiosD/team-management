package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import org.springframework.test.context.TestPropertySource

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * BV-128 + BV-141: with `app.features.power-score-visible=false` the history
 * payload is power-blind for local viewers (member AND team admin) while a
 * platform administrator still receives the per-side totals — and the WEB
 * page renders the squads exactly as shipped, with no power chips.
 */
@TestPropertySource(properties = "app.features.power-score-visible=false")
class MatchHistoryPowerBlindIntegrationSpec extends MatchHistoryFixtures {

    def "test_BV-141 the flag-OFF history page renders structure-only — no power chips anywhere"() {
        given: "a recorded 5v5 with the ratings settled"
        def teamId = teamIdOf("admin-1", "FC Blind")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1", 3, 1)
        settleRatings(10)

        when: "a member opens the history page"
        def page = mvc.perform(get("/teams/" + teamId + "/history")
                .with(JwtSupport.account("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString

        then: "the squads render exactly as shipped — zero power chips anywhere"
        page.contains('class="pchip"')
        !page.contains('class="pow-chip"')
        !page.contains("Total power")
    }

    def "test_BV-128 flag-OFF history hides powerA/powerB from members and admins; platform admins still see them"() {
        given: "a recorded 5v5 with the ratings settled"
        def teamId = teamIdOf("admin-1", "FC Blind")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1", 3, 1)
        settleRatings(10)
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }

        when:
        def member = json.readTree(historyBody(teamId, "member-4"))
        def admin = json.readTree(historyBody(teamId, "admin-1"))
        def platform = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.admin("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString)

        then:
        [member, admin].every { payload ->
            !payload[0].has("powerA") && !payload[0].has("powerB")
        }
        and: "the platform-admin bypass reaches the history totals"
        platform[0].powerA.intValue() == sidePowerSum(voters.take(5))
        platform[0].powerB.intValue() == sidePowerSum(voters.drop(5))
    }
}
