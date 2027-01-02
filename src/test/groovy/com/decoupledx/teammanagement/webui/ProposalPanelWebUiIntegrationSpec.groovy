package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.TeamManagementApplication
import com.decoupledx.teammanagement.testinfra.JwtSupport
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * The proposal panel WEB UI (BV-135…139 black-box, THIN per the webui test
 * policy): invariant-level assertions only — role × flag visibility,
 * redaction/leak scans (no per-player power to members, no strip to members,
 * finalize never referenced), routing/status codes and the honest-flash
 * semantics. NO exact-markup pins (no counts, no formatted substrings); the
 * rendered-UX detail belongs to the E2E layer.
 */
class ProposalPanelWebUiIntegrationSpec extends ProposalWebUiFixtures {

    def "test_BV-135 the member panel shows side totals WITHOUT per-player power or the strip"() {
        given:
        def fixture = confirmedProposal()

        when:
        def page = matchesPage("member-1", fixture.teamId)

        then: "the panel renders inside the upcoming disclosure"
        page.contains('class="prop-panel"')
        and: "the member-visible side totals are present (server-rendered, label carried)"
        (page =~ /Total power \d+/).find()
        and: "the redaction invariants: NO per-player power chips, NO balance strip"
        !page.contains('class="pw"')
        !page.contains('details class="baldetails"')
        and: "the audit seed line stays admin-only"
        !page.contains("Seed ")
        and: "a member sees NO controls"
        !page.contains('/proposal/swap')
        !page.contains('/proposal/regenerate')
        !page.contains('Generate proposal')
        !page.contains('data-swap-player')
    }

    def "test_BV-136 the admin panel adds per-player chips, the seed line, the strip and the controls"() {
        given:
        def fixture = confirmedProposal()

        when:
        def page = matchesPage("admin-1", fixture.teamId)

        then: "the visibility matrix: per-player chips + totals + strip for the admin"
        page.contains('class="pw"')
        (page =~ /Total power \d+/).find()
        page.contains('details class="baldetails"')
        page.contains("<dt>")
        and: "the admin audit caption + the eligibility-gated controls with the revision carried"
        page.contains("Seed ")
        page.contains('/proposal/swap')
        page.contains('name="revision"')
        page.contains('/proposal/regenerate')
        page.contains('data-swap-player')
        and: "Generate renders ONLY when missing — it is absent with a proposal"
        !page.contains('Generate proposal')
        and: "the retired finalize route renders nowhere (leak scan, BV-137)"
        !page.contains("finalize")
    }

    def "test_BV-137 a raced swap keeps the panel and surfaces the honest conflict"() {
        given:
        def fixture = confirmedProposal()
        def proposal = currentProposal(fixture.teamId, fixture.matchId)
        String playerA = proposal.sideA().first().toString()
        String playerB = proposal.sideB().first().toString()
        String path = "/teams/${fixture.teamId}/matches/${fixture.matchId}/proposal/swap"

        when: "a stale revision is posted through the webui route"
        def conflict = mvc.perform(post(path)
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("revision", String.valueOf(proposal.revision() + 5))
                .param("playerA", playerA).param("playerB", playerB))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + fixture.teamId + "/matches"))
                .andExpect(flash().attribute("error",
                        "The proposal was modified in the meantime — reload and retry.")).andReturn()
        def fullPage = mvc.perform(get("/teams/${fixture.teamId}/matches")
                .with(JwtSupport.account("admin-1")).flashAttrs(conflict.flashMap))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        then: "the panel re-renders both selections with the stored revision, not the submitted one"
        assertSwapDraft(fullPage, playerA, playerB, proposal.revision())
        currentProposal(fixture.teamId, fixture.matchId).revision() == proposal.revision()
        currentProposal(fixture.teamId, fixture.matchId).seed() == proposal.seed()

        when: "the same stale write requests a fragment"
        def fragment = mvc.perform(post(path)
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("panelAjax", "1").param("revision", String.valueOf(proposal.revision() + 5))
                .param("playerA", playerA).param("playerB", playerB))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        then: "fragment replacement carries server feedback without changing the proposal"
        fragment.contains("The proposal was modified in the meantime — reload and retry.")
        fragment.contains('data-swap-player')
        assertSwapDraft(fragment, playerA, playerB, proposal.revision())
        currentProposal(fixture.teamId, fixture.matchId).revision() == proposal.revision()

        when: "a swap with the CURRENT revision succeeds"
        mvc.perform(post("/teams/" + fixture.teamId + "/matches/" + fixture.matchId + "/proposal/swap")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("revision", String.valueOf(proposal.revision()))
                .param("playerA", proposal.sideA().get(0).toString())
                .param("playerB", proposal.sideB().get(0).toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message",
                        "Proposal swapped — a new revision is live."))
        then: "the round-trip re-render carries the bumped revision"
        currentProposal(fixture.teamId, fixture.matchId).revision() == proposal.revision() + 1
    }

    private static boolean assertSwapDraft(String html, String playerA, String playerB, long revision) {
        def form = html =~ /(?s)<form\b[^>]*\bdata-swap-form\b[^>]*>(.*?)<\/form>/
        assert form.find()
        def body = form.group(1)
        ["playerA": playerA, "playerB": playerB].each { field, player ->
            def select = body =~ /(?s)<select\b(?=[^>]*\bname="${field}")[^>]*>(.*?)<\/select>/
            assert select.find()
            assert (select.group(1) =~ /<option\b(?=[^>]*\bvalue="${player}")(?=[^>]*\bselected\b)[^>]*>/).find()
        }
        assert (body =~ /<input\b(?=[^>]*\bname="revision")(?=[^>]*\bvalue="${revision}")[^>]*>/).find()
        true
    }

    def "test_BV-138 the state matrix: missing (admin/member), window-closed, legacy finalized"() {
        given: "a CLOSED still-DRAFT match with no quorum — no proposal exists"
        def teamId = teamIdOf("admin-1", "FC Missing")
        (1..8).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId)
        castBallots(teamId, matchId, (1..8).collect { "member-" + it })
        jdbc.update("UPDATE matches SET voting_closes_at = ? WHERE id = ?",
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-09-01T10:00:00Z"),
                        java.time.ZoneOffset.UTC), UUID.fromString(matchId))
        closeJobs.runDue()

        expect: "the admin sees the missing note + the Generate control"
        def adminPage = matchesPage("admin-1", teamId)
        adminPage.contains("No proposal exists for this match yet.")
        adminPage.contains('Generate proposal')
        adminPage.contains("/matches/" + matchId + '/proposal"')
        and: "the member sees the quiet note — result entry never blocked"
        def memberPage = matchesPage("member-1", teamId)
        memberPage.contains("No proposal for this match — the team can still play and record the result.")
        !memberPage.contains('Generate proposal')

        when: "a recorded result closes the window; the read-only proposal stays"
        def played = recordedProposal()
        then: "the kicked-off row renders the proposal read-only + the closed note, no actions"
        def closedPage = matchesPage("admin-1", played.teamId)
        closedPage.contains('class="prop-panel"')
        closedPage.contains("Proposal window closed")
        !closedPage.contains("/proposal/swap")
        !closedPage.contains("/proposal/regenerate")
        and: "the member's view of the closed row renders read-only too"
        matchesPage("member-1", played.teamId).contains("Proposal window closed")

        when: "the record becomes a pre-retirement LEGACY finalized one (seeded — the state is unreachable by design)"
        seedLegacyFinalized(played.teamId, played.matchId)
        then: "the legacy badge renders read-only; the audit line stays admin-only"
        def legacyPage = matchesPage("admin-1", played.teamId)
        legacyPage.contains('class="badge legacy"')
        !legacyPage.contains("/proposal/swap")
        and: "the member caption stays the quiet date-only line"
        def legacyMember = matchesPage("member-1", played.teamId)
        legacyMember.contains('class="badge legacy"')
        !legacyMember.contains("Seed ")
    }

    def "the webui generate route is the honest only-when-missing path"() {
        given: "a match that already carries a proposal"
        def withProposal = confirmedProposal()
        def existing = currentProposal(withProposal.teamId, withProposal.matchId)

        expect: "a generate POST on it is the honest conflict (Generate renders only when missing)"
        mvc.perform(post("/teams/" + withProposal.teamId + "/matches/" + withProposal.matchId + "/proposal")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error",
                        "The proposal was modified in the meantime — reload and retry."))
        currentProposal(withProposal.teamId, withProposal.matchId).revision() == existing.revision()
        and: "the missing-state fixture fills through the SUPPORTED auto flow (the fill-in confirm's re-close)"
        def teamId = teamIdOf("admin-1", "FC Generate")
        (1..8).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId)
        castBallots(teamId, matchId, (1..8).collect { "member-" + it })
        def bench = registerPending("admin-1", teamId, 2)
        jdbc.update("UPDATE matches SET voting_closes_at = ? WHERE id = ?",
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-09-01T10:00:00Z"),
                        java.time.ZoneOffset.UTC), UUID.fromString(matchId))
        closeJobs.runDue()
        asAccount("admin-1") { ratings.refresh() }
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("additionalMembers", bench[0]).param("additionalMembers", bench[1]))
                .andExpect(status().is3xxRedirection())
        assert awaitReaction(5000) {
            currentProposal(teamId, matchId) != null
        }
        def page = matchesPage("admin-1", teamId)
        page.contains('class="prop-panel"')
        !page.contains('Generate proposal')
    }

    def "disabling proposal writes keeps an existing proposal readable and removes swap targets"() {
        given: "a proposal produced normally before the application flag is turned off"
        def fixture = confirmedProposal()
        def proposal = currentProposal(fixture.teamId, fixture.matchId)
        def path = "/teams/${fixture.teamId}/matches/${fixture.matchId}"

        when: "another application instance serves the same data with proposals disabled"
        def disabled = new SpringApplicationBuilder(TeamManagementApplication).run(
                "--server.port=0", "--app.security.issuer-uri=",
                "--app.clock.fixed-instant=2026-09-01T10:00:00Z",
                "--app.match.ballot.worker-initial-delay=PT24H",
                "--app.features.proposals-enabled=false",
                "--spring.datasource.url=${POSTGRES.jdbcUrl}".toString(),
                "--spring.datasource.username=${POSTGRES.username}".toString(),
                "--spring.datasource.password=${POSTGRES.password}".toString(),
                "--app.uploads.dir=${TEST_UPLOADS_DIR}".toString())
        def disabledMvc = MockMvcBuilders.webAppContextSetup(disabled).apply(springSecurity()).build()
        def page = disabledMvc.perform(get("/teams/${fixture.teamId}/matches")
                .with(JwtSupport.account("admin-1"))).andExpect(status().isOk())
                .andReturn().response.contentAsString

        then:
        page.contains("Proposals are turned off for this app.")
        page.contains("Total power ${proposal.totalPowerA()}")
        !page.contains("${path}/proposal/swap")
        !page.contains("${path}/proposal/regenerate")
        !page.contains('data-swap-player')

        cleanup:
        disabled?.close()
    }

    def "the panel fragment endpoint serves the JS refresh target (routing + visibility)"() {
        given:
        def fixture = confirmedProposal()
        when:
        def fragment = mvc.perform(get("/teams/" + fixture.teamId + "/matches/" + fixture.matchId + "/proposal-panel")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the response is the panel fragment only, member-visibility applied"
        fragment.contains('class="prop-panel"')
        !fragment.contains("<!DOCTYPE html>")
        !fragment.contains('class="pw"')
        !fragment.contains('details class="baldetails"')
    }

    def "the result-entry prefill copies the proposal's sides — explicitly NOT an acceptance (BV-146)"() {
        given: "a proposal whose match kicked off WITHOUT a recorded result (the window stays open)"
        def fixture = confirmedProposal()
        def proposal = currentProposal(fixture.teamId, fixture.matchId)
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T18:00:00Z"),
                        java.time.ZoneOffset.UTC),
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T17:00:00Z"),
                        java.time.ZoneOffset.UTC), UUID.fromString(fixture.matchId))

        when: "the admin opens the result flow"
        def page = matchesPage("admin-1", fixture.teamId)
        then: "the Prefill intent renders when a proposal exists"
        page.contains('data-result-board')
        page.contains('value="prefill"')

        when: "the prefill submit copies the proposal into the draft"
        mvc.perform(post("/teams/" + fixture.teamId + "/matches/" + fixture.matchId + "/result/lineup")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("intent", "prefill"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("resultDraft"))
        then: "nothing was accepted or written — the proposal and ballot stay unchanged"
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 0
        def unchanged = currentProposal(fixture.teamId, fixture.matchId)
        unchanged.revision() == proposal.revision() && unchanged.seed() == proposal.seed()

        when: "the drafted sides are confirmed and the result saved through the flow"
        mvc.perform(post("/teams/" + fixture.teamId + "/matches/" + fixture.matchId + "/result/lineup")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("intent", "confirm")
                .param("sideA", unchanged.sideA().collect { it.toString() } as String[])
                .param("sideB", unchanged.sideB().collect { it.toString() } as String[]))
                .andExpect(status().is3xxRedirection())
        mvc.perform(post("/teams/" + fixture.teamId + "/matches/" + fixture.matchId + "/result")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("intent", "save").param("scoreA", "2").param("scoreB", "1")
                .param("sideA", unchanged.sideA().collect { it.toString() } as String[])
                .param("sideB", unchanged.sideB().collect { it.toString() } as String[]))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Result recorded."))
        then: "the full result records atomically; the proposal stays untouched"
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 1
        jdbc.queryForObject("SELECT count(*) FROM result_sides WHERE result_id = "
                + "(SELECT id FROM match_results WHERE match_id = ?)",
                Integer.class, UUID.fromString(fixture.matchId)) == 10
        jdbc.queryForObject("SELECT count(*) FROM assignment_proposals", Integer.class) == 1
        currentProposal(fixture.teamId, fixture.matchId).seed() == proposal.seed()
    }

    private List<String> registerPending(String adminAccount, String teamId, int count) {
        (1..count).collect { index ->
            def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                    .with(JwtSupport.account(adminAccount))
                    .contentType("application/json")
                    .content('{"fullName":"Fill-in Player ' + index + '","preferredPositions":["GK"],'
                            + '"phone":"+486000005' + index + '"}'))
                    .andExpect(status().isCreated())
                    .andReturn().response.contentAsString
            json.readTree(body).get("profileId").textValue()
        }
    }
}
