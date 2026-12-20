package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view

/**
 * The matches WEB UI (approved mockups §1–§7, black-box over real
 * PostgreSQL): the member card list with the vote flip, the status-pill
 * taxonomy, the admin creation form (all-or-nothing, flash-carried typed
 * draft), the admin size-change + manual-confirm controls, the
 * teammates-only gate and the frozen participant chips. Pages authenticate
 * via the house JwtSupport post-processor (the session chain sees the
 * injected Authentication); POSTs carry CSRF.
 */
@AutoConfigureMockMvc
class MatchWebUiIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    def cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    // --- helpers -----------------------------------------------------------

    String teamIdOf(String adminAccount, String name) {
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("teamId").textValue()
    }

    /** The votes page for the acting session. */
    def matchesPage(String account, String teamId) {
        mvc.perform(get("/teams/" + teamId + "/matches").with(JwtSupport.account(account)))
    }

    def postVote(String account, String teamId, String matchId, String action) {
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/" + action)
                .with(JwtSupport.account(account)).with(csrf()))
    }

    /** Creates a live (future kick-off) match through the admin session. */
    String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    /** Simulates the clock advancing past kick-off (REQ-21: past matches can
     *  only exist by creating future + shifting — the domain rejects the past). */
    void shiftToPast(String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    void seedBallot(String matchId, String profileId) {
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, now())",
                UUID.fromString(matchId), UUID.fromString(profileId))
    }

    void seedConfirmation(String matchId) {
        jdbc.update("UPDATE matches SET confirmed_at = now(), confirmation_source = 'QUORUM' "
                + "WHERE id = ?", UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "the member card flips with the vote affordances (BV-016)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')

        when: "the member opens the page before voting"
        def page = matchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andExpect(view().name("matches"))
                .andReturn().response.contentAsString
        then: "the OPEN card with its count, side chip and the green opt-in"
        page.contains('class="status-pill status-open"')
        page.contains("0 / 10 in")
        page.contains("5 v 5")
        page.contains("/teams/" + teamId + "/matches/" + matchId + "/vote")
        !page.contains("/opt-out")
        !page.contains('class="you-pill"')
        and: "no admin surface for a member"
        !page.contains('id="match-form"')
        !page.contains("adminctl")

        when: "the member votes in"
        postVote("member-1", teamId, matchId, "vote")
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "You're in — your opt-in is recorded."))
        then: "the re-render shows You're in + the ghost opt-out (de-confirm)"
        def votedPage = matchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        votedPage.contains('class="you-pill"')
        votedPage.contains("/teams/" + teamId + "/matches/" + matchId + "/opt-out")
        votedPage.contains("1 / 10 in")

        when: "the member reverses"
        postVote("member-1", teamId, matchId, "opt-out")
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Your opt-out is recorded — voting reopens for you."))
        then:
        matchesPage("member-1", teamId).andReturn().response.contentAsString.contains("0 / 10 in")
    }

    def "the pill taxonomy renders per state (BV-016)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def openId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
        def confirmedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
        seedBallot(confirmedId, myProfileIdOf("member-1", teamId))
        seedConfirmation(confirmedId)
        def closedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T16:00:00Z","requiredTeamSize":10,"closesPreset":"TWENTY_FOUR_HOURS"}')
        def startedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10}')
        seedBallot(startedId, myProfileIdOf("member-1", teamId))
        shiftToPast(startedId)

        expect: "all four pill states on one page"
        def page = matchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('class="status-pill status-open"')
        page.contains('class="status-pill status-confirmed"')
        page.contains('class="status-pill status-closed"')
        page.contains('class="status-pill status-started"')
        and: "quorum vs frozen count semantics"
        page.contains("0 / 10 in")
        page.contains("1 / 10 in")
        page.contains("1 in")
        and: "closed and started cards carry NO vote affordance"
        !page.contains(closedId + "/vote")
        !page.contains(startedId + "/vote")
        !page.contains(startedId + "/opt-out")
        and: "the confirmed card has no opt-in form (raced submits get the honest flash)"
        !page.contains(confirmedId + "/vote")
    }

    def "admin creation: valid submit creates; failures re-render the typed draft (BV-017)"() {
        given: "the admin opens the page"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def formPage = matchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        expect: "the creation card with the size selector; 15/18 disabled with the coming-later badge"
        formPage.contains('id="match-form"')
        formPage.contains('name="requiredTeamSize" value="15" disabled')
        formPage.contains('name="requiredTeamSize" value="18" disabled')
        formPage.contains("Coming later")
        and: "the ENFORCED kick-off entry (BV-037): date + the exact configured slot select"
        formPage.contains('data-venue-zone="Europe/Warsaw"')
        formPage.contains('name="startTime"')
        formPage.contains('<option value="10:00">')
        formPage.contains('<option value="21:30">')
        formPage.contains("Kick-offs: whole and half hours between 10:00 and 21:30")

        when: "a valid no-JS submit (offset-less values → venue-zone interpretation)"
        mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startDate", "2026-09-05")
                .param("startTime", "18:00")
                .param("label", "Friday game")
                .param("requiredTeamSize", "10"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match created."))
        then: "the no-JS value was interpreted in the VENUE zone: 18:00 Warsaw = 16:00Z"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
        jdbc.queryForObject("SELECT voting_closes_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T16:00:00Z"
        jdbc.queryForObject("SELECT closes_preset = 'KICKOFF' FROM matches", Boolean.class)

        when: "an invalid submit: no size AND an over-long label"
        def failedPost = mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startDate", "2026-09-20")
                .param("startTime", "18:00")
                .param("label", "x".repeat(61)))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", "The match could not be created."))
                .andReturn()
        def draftPage = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) failedPost.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the FULL typed draft re-renders with the per-field hints"
        draftPage.contains('value="2026-09-20"')
        draftPage.contains("Choose a required team size.")
        draftPage.contains("The label may be at most 60 characters.")
        and: "no match row was created by the failed submit"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1

        when: "an out-of-set size arrives via a direct param"
        def sizePost = mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startDate", "2026-09-20")
                .param("startTime", "18:00")
                .param("label", "Boxing day friendly")
                .param("requiredTeamSize", "11"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the honest size guard, the draft label preserved, nothing created"
        mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) sizePost.getRequest().getSession()))
                .andReturn().response.contentAsString.contains("Boxing day friendly")
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
    }

    def "teammates-only: a non-member is rejected; incomplete profiles keep the team-surface exemption (BV-018)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "a non-member session is redirected home with the honest flash"
        mvc.perform(get("/teams/" + teamId + "/matches").with(JwtSupport.account("outsider-1")))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", "You are not a member of this team"))
        and: "an incomplete profile opens the matches page — it rides the SAME"
        addMember("admin-1", "incomplete-1", teamId)
        matchesPage("incomplete-1", teamId).andExpect(status().isOk())
        and: "the gate still catches the incomplete profile on NON-team surfaces"
        mvc.perform(get("/").with(JwtSupport.account("incomplete-1")))
                .andExpect(status().is3xxRedirection())
    }

    def "size change: rejection leaves state untouched; success restates the outcome"() {
        given: "a size-10 match with twelve opt-ins (raising the count above the size)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
        12.times {
            seedBallot(matchId, registerMember("admin-1", teamId, "Player " + it))
        }
        def page = matchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        expect: "the admin controls render: disclosure + confirm button with the count"
        page.contains("adminctl")
        page.contains("Change size")
        page.contains("Confirm match (12 / 10)")

        when: "lowering below the opt-in count"
        def rejectedPost = mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/team-size")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("size", "10"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        def rejectedPage = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) rejectedPost.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the honest flash + the disclosure re-opens with the rejected radio marked"
        rejectedPage.contains("Cannot lower the required team size below the current opt-in count.")
        rejectedPage.contains('<details open="open">')
        rejectedPage.contains('name="size" value="10" checked')
        and: "the state is untouched"
        jdbc.queryForObject("SELECT required_team_size = 10 FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))

        when: "a RAISE with the count below the new size"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/team-size")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("size", "15"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message",
                        "Required size changed to 15 — 12 / 15 in, so voting reopens until the close time."))
        then:
        jdbc.queryForObject("SELECT required_team_size = 15 FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
    }

    def "manual confirm: green on unconfirmed, absent once confirmed"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')

        expect: "the confirm control on the unconfirmed card"
        matchesPage("admin-1", teamId).andReturn().response.contentAsString
                .contains("Confirm match (0 / 10)")
        when:
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account("admin-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match confirmed."))
        then: "the confirmed card keeps the CONFIRMED pill and NO confirm control"
        def confirmedPage = matchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        confirmedPage.contains('class="status-pill status-confirmed"')
        !confirmedPage.contains("/confirm")
    }

    def "post-kickoff the frozen chips render with the truncation chip"() {
        given: "a kicked-off match with five participants"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10}')
        5.times {
            seedBallot(matchId, registerMember("admin-1", teamId, "Player " + it))
        }
        shiftToPast(matchId)
        and: "a member read finalizes the match first"
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())

        expect: "the STARTED card shows 4 chips + the +1 more chip and the frozen note"
        def page = matchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('class="status-pill status-started"')
        page.contains('class="participants"')
        page.contains("Player 0")
        page.contains("Player 3")
        page.contains("+1 more")
        page.contains("Roster frozen at kick-off.")
        !page.contains("/vote")
        !page.contains("/opt-out")
    }

    def "a missing kick-off renders the visible field hint with the typed draft"() {
        given: "an admin submits a draft with NO kick-off"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def failedPost = mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("label", "Boxing day friendly")
                .param("requiredTeamSize", "10"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", "The match could not be created."))
                .andReturn()
        when: "the page re-renders the draft"
        def page = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) failedPost.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the kick-off field carries the visible reason (the generic flash"
        page.contains("Kick-off is required.")
        and: "the typed draft is preserved and nothing was created"
        page.contains('value="Boxing day friendly"')
        page.contains('name="requiredTeamSize" value="10" checked')
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "a stale or injected non-offered slot is honestly rejected (BV-037, webui input bound)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "a startTime the select never offered (e.g. quarter past — direct param)"
        def rejected = mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startDate", "2026-09-05")
                .param("startTime", "18:15")
                .param("label", "Friday game")
                .param("requiredTeamSize", "10"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        def page = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) rejected.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the defensive hint renders, the date re-fills, the select shows the placeholder"
        page.contains("This starting time is not offered — pick one of the listed slots.")
        page.contains('value="2026-09-05"')
        page.contains('value="Friday game"')
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0

        when: "a valid offered slot (half past) is accepted"
        mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startDate", "2026-09-05")
                .param("startTime", "18:30")
                .param("requiredTeamSize", "10"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match created."))
        then: "created and interpreted in the venue zone (18:30 Warsaw = 16:30Z)"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
        jdbc.queryForObject("SELECT voting_closes_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T16:30:00Z"
    }

    def "an injected off-grid instant is rejected authoritatively with its field hint (BV-037)"() {
        // The slot select makes off-grid/outside-window browser-impossible;
        // a direct startsAtInstant injection still meets the DOMAIN's
        // authoritative venue-zone revalidation (D17).
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "an injected off-grid instant (18:15 CEST)"
        def rejected = mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startsAtInstant", "2026-09-05T18:15:00+02:00")
                .param("requiredTeamSize", "10"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        def page = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) rejected.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the generic flash AND the honest field hint; the select re-renders the placeholder"
        page.contains("Kick-off must be on the whole or half hour")
        page.contains('selected="selected">— select —</option>')
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "an offset-bearing kick-off (what the JS posts) creates the exact UTC instant"() {
        // MockMvc cannot execute JS — this is the SERVER half of the design's
        // hidden-offset-field contract: the JS converts the venue-zone pick
        // to e.g. "2026-09-05T20:00:00+02:00"; the client-side conversion
        // itself is verified by owner manual QA only.
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "the JS-shaped submit lands (20:00+02:00 = 18:00Z)"
        mvc.perform(post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("startsAtInstant", "2026-09-05T20:00:00+02:00")
                .param("requiredTeamSize", "10"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match created."))
        then: "the offset is resolved — the row carries the exact UTC instant"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
        jdbc.queryForObject("SELECT starts_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T18:00:00Z"
        and: "the default close rides the same resolved instant (18:00Z)"
        jdbc.queryForObject("SELECT voting_closes_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T18:00:00Z"
    }

    def "all rendered times are venue-zone local text with canonical UTC attributes (BV-038)"() {
        given: "a summer (17:00 CEST) and a winter (17:00 CET) kick-off at the same wall clock"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10}')
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-12-05T16:00:00Z","requiredTeamSize":10}')
        and: "a kicked-off match whose votedAt chip renders too (ballot at 12:00 CEST)"
        def pastId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10}')
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(pastId), UUID.fromString(myProfileIdOf("member-1", teamId)),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-29T10:00:00Z"), ZoneOffset.UTC))
        shiftToPast(pastId)
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + pastId)
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())

        expect: "both matches display the SAME venue-zone wall clock — 17:00 — under DST"
        def page = matchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('<time datetime="2026-09-05T15:00:00Z">Sat 5 Sep 2026, 17:00</time>')
        page.contains('<time datetime="2026-12-05T16:00:00Z">Sat 5 Dec 2026, 17:00</time>')
        and: "no UTC suffix anywhere (owner design amendment)"
        !page.contains("UTC")
        and: "the frozen chip's votedAt renders in the venue zone (12:00 CEST → 29 Aug)"
        page.contains("voted 29 Aug")
        and: "the kicked-off card's time is the venue-zone wall clock (20:00 CEST)"
        page.contains('<time datetime="2026-08-30T18:00:00Z">Sun 30 Aug 2026, 20:00</time>')
        and: "the frozen roster note renders for the kicked-off card"
        page.contains("Roster frozen at kick-off.")
    }

    // --- fixtures ----------------------------------------------------------

    void addMember(String adminAccount, String memberAccount, String teamId) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account(adminAccount)))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def rawToken = json.readTree(body).get("rawToken").textValue()
        mvc.perform(post("/api/teams/" + teamId + "/join/" + rawToken)
                .with(JwtSupport.account(memberAccount)))
                .andExpect(status().isCreated())
    }

    String registerMember(String adminAccount, String teamId, String fullName) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + fullName + '","phone":"+48 600 000 000"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("profileId").textValue()
    }
}
