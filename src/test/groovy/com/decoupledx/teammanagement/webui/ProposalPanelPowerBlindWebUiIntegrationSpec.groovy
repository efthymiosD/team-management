package com.decoupledx.teammanagement.webui

import org.springframework.test.context.TestPropertySource

/**
 * BV-139 (THIN): with `app.features.power-score-visible=false` the proposal
 * panel renders STRUCTURE-ONLY for members and admins — no totals, no
 * per-player chips, no balance strip; the admin caption drops the balance
 * figure. Controls eligibility is unchanged. Invariant-level only.
 */
@TestPropertySource(properties = [
        "app.features.power-score-visible=false",
        "app.ranking.default-power-score=60"
])
class ProposalPanelPowerBlindWebUiIntegrationSpec extends ProposalWebUiFixtures {

    def "test_BV-139 the flag-OFF panel is structure-only for member and admin; controls stay"() {
        given:
        def fixture = confirmedProposal()

        expect: "the member sees the structure without any number"
        def member = matchesPage("member-1", fixture.teamId)
        member.contains('class="prop-panel"')
        !(member =~ /Total power \d+/)
        !member.contains('class="pw"')
        !member.contains('details class="baldetails"')
        and: "the admin sees the seed line WITHOUT the balance figure, strip-less zones"
        def admin = matchesPage("admin-1", fixture.teamId)
        admin.contains("Seed ")
        !admin.contains(" · balance ")
        !admin.contains('class="pw"')
        !(admin =~ /Total power \d+/)
        !admin.contains("<dt>Power imbalance</dt>")
        and: "controls eligibility is unchanged (the eligible admin keeps Swap/Regenerate)"
        admin.contains('/proposal/swap')
        admin.contains('/proposal/regenerate')
    }
}
