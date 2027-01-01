package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box webui for the admin import pages (FEAT-003, owner QA fix): the
 * payload is accepted in BOTH shapes — the canonical REST body
 * ({"players":[…]} / {"games":[…]}, what the generated import files carry)
 * AND the bare array — on the pasted AND the file path; malformed JSON that
 * is neither shape is the friendly validation flash (never a 500). The
 * sample hints show the canonical wrapped body.
 */
@AutoConfigureMockMvc
class ImportWebUiIntegrationSpec extends PostgresIntegrationSpec {

    private static final String ADMIN = "import-ui-admin"

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    // --- fixtures -----------------------------------------------------------

    String teamIdOf(String name) {
        json.readTree(mvc.perform(post("/api/teams").with(JwtSupport.account(ADMIN))
                .contentType("application/json").content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("teamId").textValue()
    }

    /** POST through the page; returns the follow-up GET page (flash applied). */
    String submitAndRender(String teamId, String path, Map<String, String> params,
                           MockMultipartFile file = null) {
        def builder = file != null
                ? multipart("/teams/" + teamId + path).file(file)
                : post("/teams/" + teamId + path)
        builder = builder.with(JwtSupport.account(ADMIN)).with(csrf())
        params.findAll { it.value != null }.each { key, value ->
            builder = builder.param(key, value)
        }
        def submitted = mvc.perform(builder)
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + teamId + path))
                .andReturn()
        mvc.perform(get("/teams/" + teamId + path)
                .with(JwtSupport.account(ADMIN))
                .session(submitted.request.session))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
    }

    // --- players page -------------------------------------------------------

    def "the players page shows the canonical wrapped sample and accepts BOTH shapes"() {
        given:
        def teamId = teamIdOf("FC Payloads")

        expect: "the sample hint shows the wrapped REST body (and the bare-array note)"
        def page = mvc.perform(get("/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(ADMIN))).andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.replaceAll('&quot;', '"').contains('{"players":')

        when: "the canonical wrapped REST body is submitted"
        def wrapped = submitAndRender(teamId, "/members/import", [
                payload: '{"players":[{"fullName":"Nick F","phone":"+306945550001"}]}'])

        then: "the success state renders with the claim-code card"
        wrapped.contains("data-testid=\"import-success\"")
        wrapped.contains("1 players imported")

        when: "the BARE array is submitted"
        def bare = submitAndRender(teamId, "/members/import", [
                payload: '[{"fullName":"Aris K","phone":"+306945550002"}]'])

        then:
        bare.contains("data-testid=\"import-success\"")
        bare.contains("1 players imported")
        and: "both rows exist"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE phone IS NOT NULL",
                Integer) == 2
    }

    def "the players page accepts the wrapped shape through the FILE upload (file wins)"() {
        given:
        def teamId = teamIdOf("FC File")
        def file = new MockMultipartFile("payloadFile", "roster.json", "application/json",
                '{"players":[{"fullName":"Nick F","phone":"+306945550003"}]}'.getBytes("UTF-8"))

        when:
        def page = submitAndRender(teamId, "/members/import", [payload: "not even looked at"], file)

        then: "the FILE wins over the (garbage) pasted text — the wrapped body imports"
        page.contains("data-testid=\"import-success\"")
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE phone = ?",
                Integer, "+306945550003") == 1
    }

    def "malformed JSON is the friendly validation flash with the draft preserved — never a 500"() {
        given:
        def teamId = teamIdOf("FC Malformed")

        when:
        def page = submitAndRender(teamId, "/members/import", [payload: '{"players": [{broken'])

        then:
        page.contains('role="alert"')
        page.contains("is not valid JSON")
        page.replaceAll('&quot;', '"').contains('{"players": [{broken') // the draft survives (escaped render)
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 1
    }

    def "a payload that is neither shape is the same friendly validation flash"() {
        given:
        def teamId = teamIdOf("FC Shape")

        when:
        def page = submitAndRender(teamId, "/members/import", [payload: '{"fullName":"Nick F"}'])

        then:
        page.contains('role="alert"')
        page.contains("is not valid JSON")
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 1
    }

    // --- matches page -------------------------------------------------------

    def "the matches page shows the canonical wrapped sample and accepts BOTH shapes"() {
        given:
        def teamId = teamIdOf("FC Match Payloads")
        def members = [[fullName: "Nick F", phone: "+306945550004"],
                       [fullName: "Aris K", phone: "+306945550005"]]
        mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(ADMIN)).contentType("application/json")
                .content(json.writeValueAsBytes([players: members])))
                .andExpect(status().isOk())

        expect: "the sample hint shows the wrapped REST body"
        def page = mvc.perform(get("/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account(ADMIN))).andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.replaceAll('&quot;', '"').contains('{"games":')

        when: "the canonical wrapped REST body is submitted"
        def wrappedBody = [games: [[label: "MD 1", kickOff: "2026-03-01T18:00:00+01:00",
                                    scoreA: 3, scoreB: 1, sideA: ["Nick F"], sideB: ["Aris K"]]]]
        def wrapped = submitAndRender(teamId, "/matches/import",
                [payload: json.writeValueAsString(wrappedBody)])

        then:
        wrapped.contains("data-testid=\"import-success\"")
        wrapped.contains("1 results imported")

        when: "the BARE array is submitted"
        def bareBody = [[kickOff: "2026-03-02T18:00:00+01:00", scoreA: 2, scoreB: 2,
                         sideA: ["Nick F"], sideB: ["Aris K"]]]
        def bare = submitAndRender(teamId, "/matches/import",
                [payload: json.writeValueAsString(bareBody)])

        then:
        bare.contains("data-testid=\"import-success\"")
        bare.contains("1 results imported")
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 2
    }

    def "malformed match JSON is the friendly validation flash with the draft preserved"() {
        given:
        def teamId = teamIdOf("FC Match Malformed")

        when:
        def page = submitAndRender(teamId, "/matches/import", [payload: '{"games": ['])

        then:
        page.contains('role="alert"')
        page.contains("is not valid JSON")
        page.replaceAll('&quot;', '"').contains('{"games": [')
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 0
    }

    def "the file path accepts the BARE array on the matches page too"() {
        given:
        def teamId = teamIdOf("FC Match File")
        mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(ADMIN)).contentType("application/json")
                .content(json.writeValueAsBytes([players: [[fullName: "Nick F", phone: "+306945550006"],
                                                           [fullName: "Aris K", phone: "+306945550007"]]])))
                .andExpect(status().isOk())
        def file = new MockMultipartFile("payloadFile", "games.json", "application/json",
                '[{"kickOff":"2026-03-05T18:00:00+01:00","scoreA":1,"scoreB":0,"sideA":["Nick F"],"sideB":["Aris K"]}]'
                        .getBytes("UTF-8"))

        when:
        def page = submitAndRender(teamId, "/matches/import", [:], file)

        then:
        page.contains("data-testid=\"import-success\"")
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 1
    }

    // --- REST contract unchanged --------------------------------------------

    def "the REST import endpoints keep their canonical wrapped contract"() {
        given:
        def teamId = teamIdOf("FC Rest Contract")

        expect: "the wrapped REST body on the API endpoints (unchanged contract tests)"
        mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(ADMIN)).contentType("application/json")
                .content('{"players":[{"fullName":"Nick F","phone":"+306945550008"}]}'))
                .andExpect(status().isOk())
        mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account(ADMIN)).contentType("application/json")
                .content('{"games":[{"kickOff":"2026-03-06T18:00:00+01:00","scoreA":2,"scoreB":1,' +
                        '"sideA":["Nick F"],"sideB":["Aris K"]}]}'))
                .andExpect(status().isOk())
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer) == 1
    }
}
