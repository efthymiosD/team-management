package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import com.decoupledx.teammanagement.testinfra.WebUserSupport
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view

/**
 * Black-box webui: the self-service profile's REQUIRED ordered preferred-
 * position MULTI-selection — an ordered round-trip (primary first), the
 * member view's joined display, and the honest field hint with the draft
 * preserved on a missing/invalid/empty submit (input preservation).
 */
@AutoConfigureMockMvc
class ProfilePositionIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    void cleanup() {
        truncate("player_preferred_positions", "player_profiles", "team_memberships",
                "team_invites", "teams")
    }

    private String selectRegion(String page) {
        page.substring(page.indexOf('id="preferredPosition"'), page.indexOf('</select>'))
    }

    private List<String> markedRoles(String select) {
        (select =~ /value="([A-Z]+)"\s+selected="selected"/).findAll().collect { it[1] }
    }

    def "the profile form carries the required position multi-select with the four roles"() {
        expect: "the first visit provisions and the multi-select renders"
        def page = mvc.perform(get("/players/me").with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andExpect(view().name("profile"))
                .andReturn().response.contentAsString
        def select = selectRegion(page)
        select.contains('multiple size="4"') && select.contains('required')
        select.contains('value="GK"') && select.contains('value="DEFENDER"')
        select.contains('value="MIDFIELDER"') && select.contains('value="ATTACKER"')
    }

    def "BV-038: saving ordered positions round-trips and the stored order is displayed"() {
        when: "the multi-select posts repeated params — MIDFIELDER first (primary), GK second"
        mvc.perform(post("/players/me/profile").with(JwtSupport.account("member-1"))
                .with(csrf()).param("fullName", "Jan Nowak")
                .param("phone", "+48 600 000 000")
                .param("preferredPosition", "MIDFIELDER").param("preferredPosition", "GK"))
                .andExpect(status().is3xxRedirection())
        then: "the stored list re-marks BOTH options"
        def page = mvc.perform(get("/players/me").with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        markedRoles(selectRegion(page)) as Set == ["GK", "MIDFIELDER"] as Set
        and: "the header displays the ORDERED i18n labels (primary first)"
        page.contains("Midfielder, Goalkeeper (GK)")
    }

    def "BV-038: a save without positions fails and renders the typed draft"() {
        when: "the position param is absent (a hand-crafted post — the multi-select always sends one)"
        def post = mvc.perform(post("/players/me/profile").with(JwtSupport.account("member-1"))
                .with(csrf()).param("fullName", "Jan Nowak")
                .param("phone", "+48 600 000 000"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the typed draft survives AND the position field carries its inline hint"
        def page = mvc.perform(get("/players/me").with(JwtSupport.account("member-1"))
                .session(post.request.session))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('value="Jan Nowak"')
        page.contains('value="+48 600 000 000"')
        page.contains('id="preferredPositionHint"')
        page.contains("Pick at least one")
        and: "no position was stored — nothing is marked selected"
        markedRoles(selectRegion(page)).isEmpty()
    }

    def "BV-038: an invalid posted position surfaces the field hint with the draft preserved"() {
        when: "a hand-crafted post with an unknown role value"
        def post = mvc.perform(post("/players/me/profile").with(JwtSupport.account("member-1"))
                .with(csrf()).param("fullName", "Jan Nowak")
                .param("phone", "+48 600 000 000").param("preferredPosition", "GOALIE"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the honest invalid-value hint renders on the position field"
        def page = mvc.perform(get("/players/me").with(JwtSupport.account("member-1"))
                .session(post.request.session))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('value="Jan Nowak"')
        page.contains('id="preferredPositionHint"')
        and: "the invalid value re-marks nothing (fixed option set)"
        markedRoles(selectRegion(page)).isEmpty()
    }

    def "BV-038: empty and duplicate position submissions keep the draft without changing stored positions"() {
        given:
        mvc.perform(post("/players/me/profile").with(WebUserSupport.webUser("position-validation"))
                .with(csrf()).param("fullName", "Saved Name").param("phone", "+48 600 000 000")
                .param("preferredPosition", "GK"))
                .andExpect(redirectedUrl("/players/me"))

        when:
        def submission = mvc.perform(post("/players/me/profile").with(WebUserSupport.webUser("position-validation"))
                .with(csrf()).param("fullName", "Typed Draft").param("phone", "+48 699 000 000")
                .param("preferredPosition", roles as String[]))
                .andExpect(redirectedUrl("/players/me")).andReturn()
        def page = mvc.perform(get("/players/me").with(WebUserSupport.webUser("position-validation"))
                .session(submission.request.session)).andExpect(status().isOk())
                .andReturn().response.contentAsString

        then:
        page.contains('value="Typed Draft"')
        page.contains('value="+48 699 000 000"')
        jdbc.queryForList("""
                SELECT pos.position FROM player_preferred_positions pos JOIN player_profiles p ON p.id = pos.profile_id
                JOIN accounts a ON a.account_id = p.account_id WHERE a.idp_subject = 'position-validation'
                ORDER BY pos.sort_order
                """, String) == ["GK"]
        jdbc.queryForObject("""
                SELECT p.full_name FROM player_profiles p JOIN accounts a ON a.account_id = p.account_id
                WHERE a.idp_subject = 'position-validation'
                """, String) == "Saved Name"

        where:
        roles << [[""], ["DEFENDER", "DEFENDER"]]
    }

    def "BV-039: a saved phone without positions still gates home until the profile is completed"() {
        given:
        def actor = WebUserSupport.webUser("position-backfill")
        mvc.perform(get("/players/me").with(actor)).andExpect(status().isOk())
        assert jdbc.update("""
                UPDATE player_profiles SET phone = '+48 600 000 000' WHERE account_id =
                    (SELECT account_id FROM accounts WHERE idp_subject = 'position-backfill')
                """) == 1

        and:
        mvc.perform(get("/").with(actor)).andExpect(redirectedUrl("/players/me"))
        def prompt = mvc.perform(get("/players/me").with(actor)).andExpect(status().isOk())
                .andReturn().response.contentAsString
        assert prompt.contains("Pick one or more")
        assert markedRoles(selectRegion(prompt)).isEmpty()

        when:
        mvc.perform(post("/players/me/profile").with(actor).with(csrf())
                .param("fullName", "Backfilled Player").param("phone", "+48 600 000 000")
                .param("preferredPosition", "MIDFIELDER").param("preferredPosition", "GK"))
                .andExpect(redirectedUrl("/players/me"))

        then:
        mvc.perform(get("/").with(actor)).andExpect(status().isOk())
        def completed = mvc.perform(get("/players/me").with(actor)).andExpect(status().isOk())
                .andReturn().response.contentAsString
        completed.contains("Midfielder, Goalkeeper (GK)")
    }

    def "a field failure elsewhere does NOT show the position hint"() {
        when: "the phone fails validation while the posted positions are VALID"
        def post = mvc.perform(post("/players/me/profile").with(JwtSupport.account("member-1"))
                .with(csrf()).param("fullName", "Jan Nowak")
                .param("phone", "600-000-000").param("preferredPosition", "GK"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the draft renders; the position hint stays off (the flash carries it)"
        def page = mvc.perform(get("/players/me").with(JwtSupport.account("member-1"))
                .session(post.request.session))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('value="Jan Nowak"')
        page.contains('value="600-000-000"')
        !page.contains('id="preferredPositionHint"')
        and: "the picked role is re-marked in the draft"
        markedRoles(selectRegion(page)) == ["GK"]
    }
}
