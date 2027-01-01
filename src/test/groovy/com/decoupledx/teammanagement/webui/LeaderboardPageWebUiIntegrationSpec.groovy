package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * The leaderboard WEB page (BV-133 black-box, THIN per the webui test
 * policy): the member-gated /teams/{teamId}/leaderboard — identity hero,
 * season selector (live + archived), the POWER column's presence, the
 * zero-games em-dash behavior, the empty state and the team-page entry link.
 * Invariant-level assertions only; state rides SUPPORTED entry points (REST
 * ballots, the close worker, the supported record flow); jdbc only for
 * clock/data-time plumbing and read-only assertions.
 */
@AutoConfigureMockMvc
class LeaderboardPageWebUiIntegrationSpec extends PostgresIntegrationSpec {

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

    // --- fixtures (supported flows) -----------------------------------------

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
        mvc.perform(post("/api/teams/" + teamId + "/join/"
                + json.readTree(body).get("rawToken").textValue())
                .with(JwtSupport.account(memberAccount)))
                .andExpect(status().isCreated())
    }

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    /** A played-and-recorded 5v5 through the SUPPORTED path: ten REST
     *  ballots, the close worker's auto-confirm at the past close, then the
     *  supported record call. Clock shifts are data-time plumbing only. */
    String playedMatch(String teamId, String admin) {
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(admin))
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
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content('{"scoreA":3,"scoreB":1,"sideA":["' + voters.take(5).join('","') + '"],'
                        + '"sideB":["' + voters.drop(5).join('","') + '"]}'))
                .andExpect(status().isCreated())
        assert awaitReaction(5000) {
            def body = mvc.perform(get("/api/teams/${teamId}/leaderboard").with(JwtSupport.account(admin)))
                    .andExpect(status().isOk()).andReturn().response.contentAsString
            json.readTree(body).get("fullList").any { row -> row.get("games").asInt() > 0 }
        }
        matchId
    }

    def page(String account, String teamId, String season = null) {
        def request = get("/teams/" + teamId + "/leaderboard").with(JwtSupport.account(account))
        if (season) {
            request = request.param("season", season)
        }
        mvc.perform(request).andExpect(status().isOk()).andReturn().response.contentAsString
    }

    // --- scenarios -----------------------------------------------------------

    def "test_BV-133 the leaderboard page renders for members with the power column, selector and entry link"() {
        given: "a team with a recorded result + one never-played member"
        def teamId = teamIdOf("admin-1", "FC Table")
        (1..11).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1")

        when:
        def html = page("member-4", teamId)

        then: "the standings render with the POWER column structure"
        html.contains('class="lb-table"')
        html.contains("<th scope=\"col\" class=\"num\">Power</th>")
        (html =~ /<td\b[^>]*class="[^"]*\blb-power\b[^"]*"[^>]*>\d+<\/td>/).find()
        and: "the no-JS Go button + the season selector"
        html.contains('data-season-select')
        html.contains('name="season"')
        html.contains(">Go</button>")
        and: "the zero-games member renders unranked (the owner-resolved em-dashes) with power present"
        html.contains(">—</td>")
        html.contains(">0-0-0</td>")
        and: "no ids/links ride the standings (no member-profile hrefs in the table)"
        def table = html.substring(html.indexOf('class="lb-table"'), html.indexOf("</table>"))
        !table.contains("/members/")
        !table.contains("data-player-link")
        and: "the team page carries the leaderboard entry link"
        def teamPage = mvc.perform(get("/teams/" + teamId).with(JwtSupport.account("member-4")))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        teamPage.contains("/teams/" + teamId + "/leaderboard")
    }

    def "test_BV-133 the empty state renders before the first result; a non-member is flashed back"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Empty")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }

        expect: "the honest empty state"
        def html = page("member-1", teamId)
        html.contains("No recorded results yet — the standings appear after the first result.")
        !html.contains('class="lb-table"')
        and: "a non-member is redirected with the translated error"
        mvc.perform(get("/teams/" + teamId + "/leaderboard").with(JwtSupport.account("outsider-1")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + teamId))
                .andExpect(flash().attribute("error", "You are not a member of this team"))
    }

    def "the season selector lists live + archived; the archived view carries the pill"() {
        given: "a played result creates Season 1; ending it opens Season 2 (supported flow)"
        def teamId = teamIdOf("admin-1", "FC Seasons")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1")
        mvc.perform(post("/teams/" + teamId + "/seasons/end")
                .with(JwtSupport.account("admin-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + teamId + "/leaderboard"))
                .andExpect(flash().attribute("message", "Season 1 ended — Season 2 is now open."))
        def archivedSeasonId = jdbc.queryForObject(
                "SELECT id FROM seasons WHERE team_id = ? ORDER BY sequence ASC LIMIT 1",
                String.class, UUID.fromString(teamId))

        expect: "the live season marked live, the archived one listed"
        def live = page("member-1", teamId)
        live.contains("(live)")
        live.contains(">Season 1</option>")
        !live.contains("Archived</span>")
        and: "the archived selection renders the pill + power (BV-131's page face)"
        def archived = page("member-1", teamId, archivedSeasonId)
        archived.contains("Archived</span>")
        (archived =~ /<td\b[^>]*class="[^"]*\blb-power\b[^"]*"[^>]*>\d+<\/td>/).find()
    }

    def "the zero-games row shows the owner-resolved em-dashes and default power"() {
        given:
        def teamId = teamIdOf("admin-1", "FC ZeroGames")
        (1..11).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1")

        when:
        def html = page("admin-1", teamId)
        then: "unranked rows show the em-dash rank/tier/win% behavior with power present"
        html.contains(">—</td>")
        html.contains('class="muted">—</span>')
        (html =~ /<td\b[^>]*class="[^"]*\blb-power\b[^"]*"[^>]*>50<\/td>/).find()
        html.contains(">0-0-0</td>")
    }
}
