package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view

/**
 * The member-facing MATCH HISTORY page (black-box over real PostgreSQL):
 * GET /teams/{teamId}/history is a presentation-only adapter over the
 * member-gated history read. Per record the date/label box, the season pill,
 * the score anchor and the two squad zones as PLAIN-TEXT snapshot chips —
 * the view exposes NO links or paths to player profiles (BV-116).
 */
@AutoConfigureMockMvc
class MatchHistoryWebUiIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    def cleanup() {
        truncate("teams", "team_memberships", "team_invites", "player_profiles")
    }

    // --- helpers (the proven played-and-recorded fixture) --------------------

    String teamIdOf(String adminAccount, String name) {
        json.readTree(mvc.perform(post("/api/teams")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("teamId").textValue()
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

    /** The self-service full-profile edit (phone required) — sets the
     *  display name through the supported entry point. */
    void saveProfile(String account, String fullName, String phone) {
        mvc.perform(post("/players/me/profile").with(JwtSupport.account(account))
                .with(csrf()).param("fullName", fullName).param("phone", phone)
                .param("preferredPosition", "GK"))
                .andExpect(status().is3xxRedirection())
    }

    /** Time shift ONLY (never business state). */
    void shiftMatch(String matchId, String startsAt, String votingClosesAt) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse(startsAt), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse(votingClosesAt), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    /** A played-and-recorded match: 10 voters auto-confirmed at close, then
     *  the result — kicked off at {@code kickoffAt}. Optional named counts
     *  and guest slots per side (defaults: 5v5, no guests). */
    String playedMatch(String teamId, String admin, String label, String kickoffAt,
            int scoreA, int scoreB, int namedA = 5, int namedB = 5, int guestsA = 0,
            int guestsB = 0) {
        def matchId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content('{"startsAt":"' + kickoffAt + '","durationMinutes":90,"label":"' + label + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        (1..10).each {
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("member-" + it))).andExpect(status().isCreated())
        }
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }
        shiftMatch(matchId, kickoffAt, "2026-08-30T09:00:00Z")
        closeJobs.runDue()
        // The recorded (played) kick-off: the original slot pulled a day
        // earlier — distinct per match so the newest-first order is asserted.
        def playedStart = Instant.parse(kickoffAt).minus(9, java.time.temporal.ChronoUnit.DAYS)
                .toString()
        def playedClose = Instant.parse("2026-08-30T09:00:00Z")
                .minus(9, java.time.temporal.ChronoUnit.DAYS).toString()
        shiftMatch(matchId, playedStart, playedClose)
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content('{"scoreA":' + scoreA + ',"scoreB":' + scoreB + ','
                        + '"sideA":["' + voters.take(namedA).join('","') + '"],'
                        + '"sideB":["' + voters.drop(namedA).take(namedB).join('","') + '"],'
                        + '"guestsA":' + guestsA + ',"guestsB":' + guestsB + '}'))
                .andExpect(status().isCreated())
        matchId
    }

    String myProfileIdOf(String account, String teamId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    def historyPage(String account, String teamId) {
        mvc.perform(get("/teams/" + teamId + "/history").with(JwtSupport.account(account)))
    }

    // --- scenarios -----------------------------------------------------------

    def "the history page renders the records newest-first with the score, season and plain-text squads (BV-116)"() {
        given: "two played-and-recorded matches, the OLDER one first"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        def older = playedMatch(teamId, "admin-1", "Sunday game",
                "2026-09-01T18:00:00Z", 2, 2)
        def newer = playedMatch(teamId, "admin-1", "Cup quarter-final",
                "2026-09-08T18:00:00Z", 3, 1)
        when: "a plain member opens the history page"
        def page = historyPage("member-4", teamId)
                .andExpect(status().isOk())
                .andExpect(view().name("history"))
                .andReturn().response.contentAsString
        then: "both records render with the score as the visual anchor"
        page.contains("Cup quarter-final") && page.contains("Sunday game")
        page.contains("3 : 1") && page.contains("2 : 2")
        and: "newest kick-off first"
        page.indexOf("Cup quarter-final") < page.indexOf("Sunday game")
        and: "the season pill and the reserved MVP zone"
        page.count('class="season-pill"') == 2
        page.count('class="placeholder-zone"') == 2
        page.contains("MVP &amp; top players — coming soon")
        and: "the squad zones render the snapshotted names as PLAIN chips"
        page.count('class="pchip"') == 20
        page.count('class="zone"') == 4
        and: "each zone head carries the DISTINCT total-power chip (presence semantics only)"
        page.contains('class="pow-chip"')
        (page =~ /aria-label="Total power \d+"/).find()
        and: "NO links or paths to player profiles anywhere on this view (BV-116)"
        !page.contains("/teams/" + teamId + "/members/")
        !page.contains("data-player-link")
        !page.contains("data-player-preview")
        and: "the entries carry only names — no profile identifiers rendered"
        !page.contains(older) && !page.contains(newer)
    }

    def "a guest-only side renders NO power chip — guests contribute nothing (BV-140)"() {
        given: "a recorded match with one named side and one guest-only side (supported path)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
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
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":5,"scoreB":3,"sideA":["' + voters[0] + '"],"sideB":[],'
                        + '"guestsA":0,"guestsB":3}'))
                .andExpect(status().isCreated())
        when:
        def page = historyPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the named side carries a power chip; the guest-only side's zone renders none (never a zero chip)"
        page.contains('class="pow-chip"')
        def sideBZone = page.substring(page.indexOf(/>Side B</), page.indexOf("placeholder-zone"))
        !sideBZone.contains("pow-chip")
    }

    def "a member removed later stays listed with the snapshotted name — and no identifier leaks (BV-116)"() {
        given: "a played match where member-7 saved a distinctive display name"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        saveProfile("member-7", "Seven Player", "+48600000007")
        playedMatch(teamId, "admin-1", "Sunday game", "2026-09-01T18:00:00Z", 2, 2)
        def removed = myProfileIdOf("member-7", teamId)
        and: "the member is removed (every match resolved — the guard permits it)"
        mvc.perform(post("/teams/" + teamId + "/members/" + removed + "/remove")
                .with(JwtSupport.account("admin-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Member removed from the team."))
        when:
        def page = historyPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the snapshotted name stays visible in the historical squad"
        page.contains("Seven Player")
        and: "the page never renders the removed member's profile id"
        !page.contains(removed)
        !page.contains("/teams/" + teamId + "/members/")
    }

    def "an empty history renders the empty state; a non-member is redirected with the translated error (BV-116)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }
        expect: "the empty state for a member"
        def page = historyPage("member-1", teamId)
                .andExpect(status().isOk())
                .andExpect(view().name("history"))
                .andReturn().response.contentAsString
        page.contains("No matches recorded yet")
        and: "a non-member is flashed back to the team page"
        mvc.perform(get("/teams/" + teamId + "/history").with(JwtSupport.account("outsider")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + teamId))
                .andExpect(flash().attribute("error",
                        "You are not a member of this team"))
    }

    // --- FEAT-003: imported results render with the imported marker (BV-018) --

    def "an imported history row renders its label with the imported marker and no match navigation (BV-018)"() {
        given: "a team with an imported game only (no Match row exists for it)"
        def teamId = teamIdOf("admin-1", "FC Imported")
        mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"players":[{"fullName":"Import Nick","phone":"+306945550011"},'
                        + '{"fullName":"Import Aris","phone":"+306945550012"}]}'))
                .andExpect(status().isOk())
        mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"games":[{"label":"Matchday 1","kickOff":"2026-02-20T18:00:00+01:00",'
                        + '"scoreA":2,"scoreB":1,"sideA":["Import Nick"],"sideB":["Import Aris"],'
                        + '"guestsA":0,"guestsB":0}]}'))
                .andExpect(status().isOk())

        when: "a member opens the history page"
        def page = mvc.perform(get("/teams/" + teamId + "/history").with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andExpect(view().name("history"))
                .andReturn().response.contentAsString

        then: "the row renders its persisted label and the imported marker"
        page.contains("Matchday 1")
        page.contains("Imported")
        and: "both pills render (the imported marker + the season pill) with NO match navigation"
        page.count('class="season-pill"') == 2
        and: "the imported row carries the per-side power chips too (BV-140)"
        page.contains('class="pow-chip"')
        and: "the squads render as plain-text names — no profile links (BV-116)"
        page.contains("Import Nick") && page.contains("Import Aris")
        !page.contains("/teams/" + teamId + "/members/")
    }

    // --- per-side guest indicator --------------------------------------------

    def "the guest indicator renders exactly for sides with guests and stays silent on guestless ones"() {
        given: "a guestful app game (uneven named squads so the stored slots stay 2:1)"
        def teamId = teamIdOf("admin-1", "FC Guests")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1", "Guestful game", "2026-09-01T18:00:00Z",
                2, 1, 4, 5, 2, 1)
        and: "a guestless app game and an UNEVEN imported game (one padded guest on side A)"
        playedMatch(teamId, "admin-1", "Guestless game", "2026-09-08T18:00:00Z", 1, 0)
        mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"players":[{"fullName":"Import Nick","phone":"+306945550011"},'
                        + '{"fullName":"Import Aris","phone":"+306945550012"},'
                        + '{"fullName":"Import Vasilis","phone":"+306945550013"}]}'))
                .andExpect(status().isOk())
        mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"games":[{"label":"Uneven imported day",'
                        + '"kickOff":"2026-02-20T18:00:00+01:00","scoreA":2,"scoreB":0,'
                        + '"sideA":["Import Nick"],"sideB":["Import Aris","Import Vasilis"],'
                        + '"guestsA":0,"guestsB":0}]}'))
                .andExpect(status().isOk())

        when: "a member opens the history page"
        def page = historyPage("member-3", teamId)
                .andExpect(status().isOk())
                .andExpect(view().name("history"))
                .andReturn().response.contentAsString

        then: "the indicator renders for the three sides WITH guests — app A (+2), app B (+1) and the padded imported A (+1)"
        page.count('class="pchip guest-chip"') == 3
        page.count('<span>+2 guests</span>') == 1
        page.count('<span>+1 guest</span>') == 2
        page.count('class="guest-glyph"') == 3
        and: "the guestless sides render NO indicator (no +0 noise)"
        !page.contains("+0")
        and: "the app squads still render their plain-text name chips untouched"
        page.count('class="pchip"') == 22
        and: "the imported marker stays intact"
        page.contains("Imported")
        and: "still NO links or paths to player profiles anywhere (BV-116)"
        !page.contains("/teams/" + teamId + "/members/")
    }
}
