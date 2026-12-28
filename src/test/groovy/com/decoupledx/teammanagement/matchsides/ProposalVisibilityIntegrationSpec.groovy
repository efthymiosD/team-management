package com.decoupledx.teammanagement.matchsides

import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.TestPropertySource

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@AutoConfigureMockMvc
@TestPropertySource(properties = ["app.features.power-score-visible=false", "app.ranking.default-power-score=60"])
class ProposalVisibilityIntegrationSpec extends ProposalFixtures {

    def "test_BV-036_BV-059_flag_off_keeps_calculation_and_local_actions_but_only_platform_displays_power"() {
        given:
        def member = player("Member", MEMBER)
        def platform = player("Platform member", PLATFORM)
        player("Other admin", FOREIGN, "ADMIN", team("Other team"))
        def match = kickoff([captain, member, platform])

        when:
        def created = proposed(match)
        def local = body(read(match, CAPTAIN))
        def player = body(read(match, MEMBER))
        def admin = body(read(match, PLATFORM, true))
        def updated = body(submit(match, "/regenerate").andExpect(status().isOk()))
        def finalView = body(submit(match, "/finalize").andExpect(status().isOk()))

        then:
        [created, local, player, updated, finalView].every { proposal ->
            proposal.strengths.every { !it.containsKey("power") && !it.containsKey("rating") }
            && !proposal.containsKey("balanceScore") && !proposal.containsKey("penaltyScore")
        }
        admin.strengths*.power.unique() == [60]
        admin.balanceScore == 0
        admin.penaltyScore == 0
        admin.strengths.every { !it.containsKey("rating") && !it.containsKey("ratedProfileId") }
        admin.sideA == created.sideA
        admin.sideB == created.sideB
        admin.bench == created.bench
        !admin.containsKey("forecast")
        frozen(match, 1)*.power.unique() == [60d]
        frozen(match, 2)*.power.unique() == [60d]
        rows("player_ratings") == 0
        finalView.state == "FINALIZED"
        rows("assignment_history") == 3
        read(match, FOREIGN).andExpect(status().isForbidden())
    }
}
