package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.regex.Pattern
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.mock.web.MockHttpSession
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.hamcrest.Matchers.containsInAnyOrder
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view

/**
 * The matches WEB UI (black-box over real
 * PostgreSQL): /matches is the aggregate home (hero + compact rows + filter
 * chips + enforced-entry creation form), /teams/{teamId}/matches the
 * team-locked same template. The status-pill taxonomy, the vote flip, the
 * duration presets, the auto-refreshing slot select (JS), the teammates-only and
 * profile-completion gates, the venue-zone display rules. Pages authenticate
 * via the house JwtSupport post-processor; POSTs carry CSRF.
 */
@AutoConfigureMockMvc
class MatchWebUiIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()


    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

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
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+486000000' + phoneSeq.incrementAndGet() + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("profileId").textValue()
    }

    String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    /** Simulates the clock advancing past kick-off (past matches can
     *  only exist by creating future + shifting — the domain rejects the past). */
    void shiftToPast(String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    void seedBallot(String matchId, String profileId) {
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, now())",
                UUID.fromString(matchId), UUID.fromString(profileId))
    }

    void seedConfirmation(String matchId) {
        jdbc.update("UPDATE matches SET status = 'CONFIRMED', ballot_state = 'CLOSED', "
                + "confirmed_at = now(), confirmation_source = 'AUTO', confirmed_size = 10 "
                + "WHERE id = ?", UUID.fromString(matchId))
    }

    /** Clock shift + the CONFIRMED stamp: only a confirmed match finalizes
     *  its kick-off snapshot (a played match is a confirmed one). */
    void shiftPlayed(String matchId) {
        shiftToPast(matchId)
        seedConfirmation(matchId)
    }

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    /** The team-locked matches page (the team page's Matches button target). */
    def teamMatchesPage(String account, String teamId) {
        mvc.perform(get("/teams/" + teamId + "/matches").with(JwtSupport.account(account)))
    }

    /** The MAIN aggregate page. */
    def matchesHome(String account) {
        completeProfile(account)
        mvc.perform(get("/matches").with(JwtSupport.account(account)))
    }

    /** /matches is NOT gate-exempt: an incomplete
     *  profile is redirected to /players/me — complete it before the page. */
    def completeProfile(String account, String name = "Test Player") {
        mvc.perform(post("/players/me/profile").with(JwtSupport.account(account))
                .with(csrf()).param("fullName", name)
                .param("phone", "+486000000" + phoneSeq.incrementAndGet()).param("preferredPosition", "GK"))
                .andExpect(status().is3xxRedirection())
    }

    def aggregatePost(String account, Map<String, String> params) {
        completeProfile(account)
        def request = post("/matches").with(JwtSupport.account(account)).with(csrf())
        params.each { key, value -> request.param(key, value) }
        mvc.perform(request)
    }

    def teamScopedPost(String account, String teamId, Map<String, String> params) {
        def request = post("/teams/" + teamId + "/matches")
                .with(JwtSupport.account(account)).with(csrf())
        params.each { key, value -> request.param(key, value) }
        mvc.perform(request)
    }

    // --- team-scoped page (the team page's Matches button) ------------------

    def "the team-locked page renders the pill taxonomy and vote flip"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def openId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        def confirmedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')
        seedBallot(confirmedId, myProfileIdOf("member-1", teamId))
        seedConfirmation(confirmedId)
        def closedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T16:00:00Z","closesPreset":"TWENTY_FOUR_HOURS","durationMinutes":90}')
        def startedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","durationMinutes":90}')
        seedBallot(startedId, myProfileIdOf("member-1", teamId))
        shiftToPast(startedId)

        when:
        def page = teamMatchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andExpect(view().name("matches"))
                .andReturn().response.contentAsString
        then: "all four pill states on one page (compact rows)"
        page.contains('class="status-pill status-open"')
        page.contains('class="status-pill status-confirmed"')
        page.contains('class="status-pill status-closed"')
        page.contains('class="status-pill status-started"')
        and: "closed and started rows carry NO vote affordance"
        !page.contains(closedId + "/vote")
        !page.contains(startedId + "/vote")
        !page.contains(startedId + "/opt-out")
        and: "the confirmed row has no opt-in form"
        !page.contains(confirmedId + "/vote")

        when: "the member votes on the open row"
        mvc.perform(post("/teams/" + teamId + "/matches/" + openId + "/vote")
                .with(JwtSupport.account("member-1")).with(csrf()).param("back", "team"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + teamId + "/matches"))
                .andExpect(flash().attribute("message", "You're in — your opt-in is recorded."))
        then: "the page re-renders the flip"
        def votedPage = teamMatchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        votedPage.contains('class="you-pill"')
        votedPage.contains(openId + "/opt-out")
        and: "the admin controls are absent for a member"
        !votedPage.contains('id="match-form"')
    }

    def "the team-scoped creation form: enforced day+slot entry, presets, draft"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def formPage = teamMatchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        expect: "the enforced entry: day select + slot select + preset radios; NO size\n  input — the ballot resolves the size (BV-093 UI part)"
        formPage.contains('name="startDate"')
        formPage.contains('name="startTime"')
        formPage.contains('name="closesPreset" value="KICKOFF" checked')
        !formPage.contains('name="requiredTeamSize"')
        formPage.contains("Match size — the vote decides it")
        formPage.contains("10 (5 v 5) or 12 (6 v 6) players when voting closes")
        and: "the reserved presets render as NON-interactive dashed chips"
        formPage.contains('class="coming-chip"')
        formPage.contains("15 players · Coming later")
        formPage.contains("18 players · Coming later")
        formPage.contains('data-venue-zone="Europe/Warsaw"')
        and: "the duration select renders visible labels for the configured presets"
        formPage.contains('id="matchDuration"') && formPage.contains('name="durationMinutes"')
        formPage.indexOf('id="matchDuration"') < formPage.indexOf('id="matchCloseLegend"')
        (formPage =~ /<option value="60"\s+selected="selected">1 h<\/option>/).find()
        formPage.contains('<option value="150">2.5 h</option>')

        when: "a valid no-JS submit (18:00 Warsaw = 16:00Z, KICKOFF default);\n  the RETIRED size param rides along and is simply ignored (BV-093)"
        teamScopedPost("admin-1", teamId, [
                startDate: "2026-09-05",
                startTime: "18:00",
                label: "Friday game",
                requiredTeamSize: "10", durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/teams/" + teamId + "/matches"))
                .andExpect(flash().attribute("message", "Match created."))
        then: "the KICKOFF preset: close == the resolved start"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
        jdbc.queryForObject("SELECT voting_closes_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T16:00:00Z"
        jdbc.queryForObject("SELECT closes_preset = 'KICKOFF' FROM matches", Boolean.class)

        when: "a stale slot: today's already-passed hour (the enforced select hides it,\n  but a stale render can still post it)"
        def failedPost = teamScopedPost("admin-1", teamId, [
                startDate: "2026-09-01",
                startTime: "10:00",
                label: "Stale slot game",
                durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", "The match could not be created."))
                .andReturn()
        def draftPage = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) failedPost.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the honest hint + the FULL typed draft re-renders"
        draftPage.contains("That kick-off time has already passed or is no longer offered")
        draftPage.contains('value="2026-09-01"')
        draftPage.contains('value="Stale slot game"')
        (draftPage =~ /<option value="90"\s+selected="selected">1\.5 h<\/option>/).find()
        and: "nothing was created"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1

        when: "an over-long label"
        def labelPost = teamScopedPost("admin-1", teamId, [
                startDate: "2026-09-05",
                startTime: "18:00",
                label: "x".repeat(61),
                durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then:
        mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .session((MockHttpSession) labelPost.getRequest().getSession()))
                .andReturn().response.contentAsString
                .contains("The label may be at most 60 characters.")
    }

    def "the aggregate creation rejects a non-admin team honestly with the draft"() {
        given: "the viewer is a plain MEMBER of one team and an ADMIN of another"
        def memberTeam = teamIdOf("admin-1", "FC Dynamo")
        def adminTeam = teamIdOf("admin-2", "FC Athena")
        addMember("admin-1", "mixed-1", memberTeam)
        addMember("admin-2", "mixed-1", adminTeam)
        // mixed-1 admins adminTeam (promoted) so the aggregate form renders;
        // the picker lists admin teams only — the member team is the rejection.
        mvc.perform(post("/api/teams/" + adminTeam + "/members/"
                + myProfileIdOf("mixed-1", adminTeam) + "/promote")
                .with(JwtSupport.account("admin-2")))
                .andExpect(status().isOk())
        def formPage = matchesHome("mixed-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        expect: "the team picker lists ADMIN teams only"
        formPage.contains("FC Athena")
        !formPage.contains("<option" + " value=\"" + memberTeam + "\">FC Dynamo</option>")

        when: "a direct param names the member team"
        completeProfile("mixed-1")
        def failedPost = aggregatePost("mixed-1", [
                teamId: memberTeam,
                startDate: "2026-09-05",
                startTime: "18:00",
                label: "Forbidden team game", durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error", "Only team administrators may perform this action"))
                .andReturn()
        def draftPage = mvc.perform(get("/matches")
                .with(JwtSupport.account("mixed-1"))
                .session((MockHttpSession) failedPost.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the draft is preserved (honest, never a silent fallback); the\n  picker cannot re-mark a team the viewer does not admin"
        draftPage.contains('value="Forbidden team game"')
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "the aggregate form: day+slot+preset creation creates via the picked team (aggregate)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "an aggregate submission with the TWO_HOURS preset"
        aggregatePost("admin-1", [
                teamId: teamId,
                startDate: "2026-09-05",
                startTime: "18:00",
                closesPreset: "TWO_HOURS",
                label: "Aggregate game", durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/matches"))
                .andExpect(flash().attribute("message", "Match created."))
        then: "the server resolved close = start − 2 h"
        jdbc.queryForObject("SELECT voting_closes_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T14:00:00Z"
        jdbc.queryForObject("SELECT closes_preset = 'TWO_HOURS' FROM matches", Boolean.class)
    }

    def "the fallback submit button is gone — the slot list auto-refreshes via JS"() {
        // The visible action=slots fallback is REMOVED — the slot list
        // refreshes automatically on every day/team dropdown change (JS,
        // outside MockMvc's reach). The server's honest stale-slot check
        // stays as the no-JS backstop for the stale-slot case.
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "exactly ONE submit button in the creation form — no action=slots"
        def formPage = matchesHome("admin-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        formPage.contains('id="match-form"')
        !formPage.contains('value="slots"')
        !formPage.contains("Show slots for the chosen date")

        when: "a posted action=slots is just an unknown param — the creation proceeds normally"
        aggregatePost("admin-1", [
                teamId: teamId,
                startDate: "2026-09-05",
                startTime: "18:00",                durationMinutes: "90",
                action: "slots"])
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match created."))
        then:
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
    }

    // --- aggregate page (the MAIN page) -------------------------------------

    def "the aggregate lists both teams' matches with attribution and chips"() {
        given:
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        def teamB = teamIdOf("admin-2", "FC Athena")
        addMember("admin-1", "member-1", teamA)
        addMember("admin-2", "member-1", teamB)
        createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        createdMatchId("admin-2", teamB,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')

        when:
        def page = matchesHome("member-1")
                .andExpect(status().isOk())
                .andExpect(view().name("matches"))
                .andReturn().response.contentAsString
        then: "both teams' matches appear with team attribution"
        page.contains("FC Dynamo")
        page.contains("FC Athena")
        and: "the filter chips render with aria-pressed state"
        page.contains('aria-pressed="false"')
        page.contains("All my teams")
        and: "the hero is the earliest kick-off (team A's)"
        page.contains('name="upcoming-matches" open="open"')
        and: "the nav carries the Matches link as primary"
        page.contains('href="/matches"')
    }

    def "the filter composes; unknown ids are ignored; removed-team exclusion visible"() {
        given: "the viewer in two teams, a match each, then REMOVED from team A"
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        def teamB = teamIdOf("admin-2", "FC Athena")
        addMember("admin-1", "member-1", teamA)
        addMember("admin-2", "member-1", teamB)
        createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        createdMatchId("admin-2", teamB,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')
        // the safeguard blocks removals while a match is unresolved — cancel first
        def teamAMatchId = jdbc.queryForObject(
                "SELECT id FROM matches WHERE team_id = ? LIMIT 1", String.class, UUID.fromString(teamA))
        mvc.perform(post("/api/teams/" + teamA + "/matches/" + teamAMatchId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
        mvc.perform(delete("/api/teams/" + teamA + "/members/" + myProfileIdOf("member-1", teamA))
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())

        expect: "the aggregate excludes the removed team's match (membership rule)"
        def page = matchesHome("member-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        !page.contains("FC Dynamo")
        page.contains("FC Athena")
        and: "a filter naming the removed team intersects to EMPTY — no rows (the\n  clear-filter chip stays, its team name is on the chip itself)"
        def filtered = mvc.perform(get("/matches").param("team", teamA)
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        !filtered.contains('class="compact-row"')
        and: "an unknown id is IGNORED (the remaining filter applies)"
        def unknownIgnored = mvc.perform(get("/matches")
                .param("team", teamB + "," + UUID.randomUUID())
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        unknownIgnored.contains("FC Athena")
    }

    def "the hero renders for the nearest non-started match; degrade when none"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)

        when: "no matches at all → the no-matches empty state"
        def emptyPage = matchesHome("member-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then:
        emptyPage.contains("No matches yet")
        !emptyPage.contains('name="upcoming-matches"')

        when: "two future matches — the hero is the earliest"
        def second = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')
        def earliest = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        def heroPage = matchesHome("member-1")
                .andExpect(status().isOk())
                .andExpect(model().attribute("expandedMatchId", UUID.fromString(earliest)))
                .andReturn().response.contentAsString
        then:
        heroPage.count('name="upcoming-matches"') == 2
        heroPage.count('name="upcoming-matches" open="open"') == 1
        heroPage.indexOf('datetime="2026-09-05T15:00:00Z"') <
                heroPage.indexOf('datetime="2026-09-06T15:00:00Z"')

        when: "the hero match kicks off (shift) — the other becomes the hero"
        shiftToPast(earliest)
        def nextHeroPage = matchesHome("member-1")
                .andExpect(status().isOk())
                .andExpect(model().attribute("expandedMatchId", UUID.fromString(second)))
                .andReturn().response.contentAsString
        then:
        nextHeroPage.contains('datetime="2026-09-06T15:00:00Z"')
        nextHeroPage.contains("Past")

        when: "every match has kicked off"
        shiftToPast(second)
        def lastMatch = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-09T15:00:00Z","durationMinutes":90}')
        shiftToPast(lastMatch)
        def degraded = matchesHome("member-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the hero degrades to the summary strip + nothing-to-vote-on state"
        !degraded.contains('name="upcoming-matches"')
        degraded.contains("Nothing to vote on right now.")
        degraded.contains('class="compact-row"')
    }

    def "the aggregate vote flows flip the hero CTA with team attribution (aggregate)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')

        when:
        def page = matchesHome("member-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the hero carries the big CTA + team attribution"
        page.contains('name="upcoming-matches" open="open"')
        page.contains("FC Dynamo")
        page.contains('/teams/' + teamId + '/matches/' + matchId + '/vote')

        when:
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/vote")
                .with(JwtSupport.account("member-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/matches"))
                .andExpect(flash().attribute("message", "You're in — your opt-in is recorded."))
        then: "the hero re-renders You're in + the opt-out ghost"
        def votedPage = matchesHome("member-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        votedPage.contains('class="you-pill"')
        votedPage.contains('/teams/' + teamId + '/matches/' + matchId + '/opt-out')
    }

    def "teammates see opt-ins, profile links and the full frozen roster"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "voter-1", teamId)
        addMember("admin-1", "viewer-1", teamId)
        completeProfile("voter-1", "Visible Voter")
        completeProfile("viewer-1")
        def voter = myProfileIdOf("voter-1", teamId)
        def photo = new MockMultipartFile("photo", "roster-example.png", "image/png", [0x89, 0x50] as byte[])
        def photoPath = json.readTree(mvc.perform(multipart("/api/players/me/photo").file(photo)
                .with(JwtSupport.account("voter-1"))).andExpect(status().isOk())
                .andReturn().response.contentAsString).get("photoPath").textValue()
        def firstMatchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        def second = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')
        String path = "/teams/${teamId}/matches/${second}"
        String profileLink = "/teams/${teamId}/members/${voter}"

        when: "the voter RSVPs on the second match"
        def vote = mvc.perform(post(path + "/vote").with(JwtSupport.account("voter-1")).with(csrf())
                .param("team", teamId))
                .andExpect(redirectedUrl("/matches?team=" + teamId))
                .andReturn()
        def viewerPage = teamMatchesPage("viewer-1", teamId).andExpect(status().isOk())
                .andReturn().response.contentAsString
        then:
        mvc.perform(get("/matches").param("team", teamId).with(JwtSupport.account("voter-1"))
                .flashAttrs(vote.flashMap))
                .andExpect(status().isOk())
                .andExpect(model().attribute("expandedMatchId", UUID.fromString(second)))
        and: "the upcoming voter link has the adjacent preview that shared JS opens"
        def affordance = viewerPage =~ /(?s)<a\b(?=[^>]*\bdata-player-link\b)[^>]*\bhref="${Pattern.quote(profileLink)}"[^>]*>.*?<\/a>\s*<div\b[^>]*\bdata-player-preview\b[^>]*>/
        affordance.find()
        affordance.group().contains(photoPath)
        mvc.perform(get(profileLink).with(JwtSupport.account("viewer-1"))).andExpect(status().isOk())

        when: "the voter opts out"
        mvc.perform(post(path + "/opt-out").with(JwtSupport.account("voter-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
        then:
        !teamMatchesPage("viewer-1", teamId).andExpect(status().isOk())
                .andReturn().response.contentAsString.contains(profileLink)

        when: "the match is resolved (played + recorded) so the removal is permitted"
        def teammates = (1..8).collect { "roster-player-${it}".toString() }
        teammates.each { addMember("admin-1", it, teamId) }
        (["admin-1", "voter-1"] + teammates).each { account ->
            mvc.perform(post("/api${path}/ballot").with(JwtSupport.account(account)))
                    .andExpect(status().isCreated())
        }
        jdbc.update("UPDATE matches SET voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.parse("2026-09-01T10:00:00Z"), UUID.fromString(second))
        closeJobs.runDue()
        shiftToPast(second)
        teamMatchesPage("viewer-1", teamId).andExpect(status().isOk())
        def representative = myProfileIdOf(teammates.first(), teamId)
        mvc.perform(post("/api${path}/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":2,"scoreB":1,'
                        + '"sideA":["' + voter + '"],'
                         + '"sideB":["' + representative + '"]}'))
                .andExpect(status().isCreated())
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + firstMatchId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
        mvc.perform(delete(profileLink.replaceFirst("/teams", "/api/teams"))
                .with(JwtSupport.account("admin-1"))).andExpect(status().isNoContent())
        awaitReaction(5000) {
            jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        }
        def past = teamMatchesPage("viewer-1", teamId).andExpect(status().isOk())
                .andReturn().response.contentAsString
        then:
        teammates.every { account ->
            past.contains("/teams/${teamId}/members/${myProfileIdOf(account, teamId)}")
        }
        past.contains("Visible Voter")
        !past.contains(profileLink)
        !past.contains(photoPath)
    }

    def "the aggregate falls back to a venue-local range with the match date's UTC offset"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-12-05T16:00:00Z","durationMinutes":90}')

        expect: "summer 15:00Z and winter 16:00Z BOTH render 17:00 venue-zone"
        def page = matchesHome("member-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('<time data-match-start datetime="2026-09-05T15:00:00Z">Sat, Sep 5, 2026, 17:00</time>')
        page.contains('<time data-match-end datetime="2026-09-05T16:30:00Z">18:30</time>')
        page.contains('(venue time, UTC+2)</small>')
        page.contains('<time data-match-start datetime="2026-12-05T16:00:00Z">Sat, Dec 5, 2026, 17:00</time>')
        page.contains('<time data-match-end datetime="2026-12-05T17:30:00Z">18:30</time>')
        page.contains('(venue time, UTC+1)</small>')
        page.contains('data-match-deadline')
        page.contains('<time datetime="2026-12-05T16:00:00Z">Sat, Dec 5, 2026, 17:00</time>')
        !page.contains('(1.5 h)')
    }

    def "the aggregate gate: incomplete profile is onboarded first; complete renders"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "incomplete-1", teamId)

        expect: "an incomplete profile (no saved phone) is redirected to the profile"
        mvc.perform(get("/matches").with(JwtSupport.account("incomplete-1")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/players/me"))
        and: "a COMPLETE profile renders the aggregate"
        mvc.perform(post("/players/me/profile").with(JwtSupport.account("incomplete-1"))
                .with(csrf()).param("fullName", "Incomplete One").param("phone", "+486000000" + phoneSeq.incrementAndGet()).param("preferredPosition", "GK"))
                .andExpect(status().is3xxRedirection())
        matchesHome("incomplete-1")
                .andExpect(status().isOk())
                .andExpect(view().name("matches"))
    }

    def "a kick-off that raced the clock past the render is the domain's backstop (webui)"() {
        // With the enforced selects the form cannot offer a past kick-off; the
        // ONE webui-reachable path is a render-submit clock race. Simulated by
        // posting a TODAY slot that the render legitimately offered (12:30 was
        // remaining at the fixed clock) — the domain re-validates and the
        // honest rejection renders with the draft preserved. (The fixed test
        // clock makes 12:30 today future at submission, so the TRUE race is
        // covered at the REST boundary; here we pin the draft
        // preservation for the slot-unavailable sibling case.)
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "admin-member-1", teamId)
        mvc.perform(post("/api/teams/" + teamId + "/members/"
                + myProfileIdOf("admin-member-1", teamId) + "/promote")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())

        when: "a PAST day + a slot that the enforced select would never offer"
        def failedPost = aggregatePost("admin-member-1", [
                teamId: teamId,
                startDate: "2026-08-31",
                startTime: "18:00",
                label: "Raced game", durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andReturn()
        def page = mvc.perform(get("/matches")
                .with(JwtSupport.account("admin-member-1"))
                .session((MockHttpSession) failedPost.getRequest().getSession()))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the past day's remaining list is empty → the honest stale-slot hint;\n  the un-offerED day re-renders as the placeholder (nothing invalid is offered)"
        page.contains("That kick-off time has already passed or is no longer offered")
        page.contains('value="Raced game"')
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "the page's own session-chain slots route serves the auto-refetch (webui)"() {
        // The webui's fetch carries the SESSION cookie, not a Bearer token —
        // the browser route on the session chain is what the dropdown
        // actually hits (the cross-chain bug correction fixed; the JWT REST
        // endpoint stays for API consumers).
        given: "the fixed clock is 10:00Z = 12:00 Warsaw — today's remaining slots start at 12:30"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)

        expect: "a member (session user) gets today's REMAINING slots as a bare array"
        mvc.perform(get("/teams/" + teamId + "/kick-off-slots")
                .param("date", "2026-09-01")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andExpect(content().json('["12:30","13:00","13:30","14:00","14:30","15:00",'
                        + '"15:30","16:00","16:30","17:00","17:30","18:00","18:30","19:00",'
                        + '"19:30","20:00","20:30","21:00","21:30"]'))
        and: "a future date gets the full grid∩window list"
        mvc.perform(get("/teams/" + teamId + "/kick-off-slots")
                .param("date", "2026-09-05")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andExpect(content().json('["10:00","10:30","11:00","11:30","12:00","12:30",'
                        + '"13:00","13:30","14:00","14:30","15:00","15:30","16:00","16:30","17:00",'
                        + '"17:30","18:00","18:30","19:00","19:30","20:00","20:30","21:00","21:30"]'))
        and: "a non-member is 403 NOT_TEAM_MEMBER"
        mvc.perform(get("/teams/" + teamId + "/kick-off-slots")
                .param("date", "2026-09-05")
                .with(JwtSupport.account("outsider-1")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "an absent/unparseable date is 400 VALIDATION_FAILED"
        mvc.perform(get("/teams/" + teamId + "/kick-off-slots")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
        mvc.perform(get("/teams/" + teamId + "/kick-off-slots")
                .param("date", "not-a-date")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
    }

    // --- match duration (config presets + open-ended play) -------------------

    def "the creation form offers exactly the configured presets (BV-053)"() {
        given:
        teamIdOf("admin-1", "FC Dynamo")
        when:
        def page = matchesHome("admin-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then:
        def form = page.substring(page.indexOf('id="matchDuration"'),
                page.indexOf('</select>', page.indexOf('id="matchDuration"')))
        page.indexOf('id="matchDuration"') < page.indexOf('id="matchCloseLegend"')
        form.contains('name="durationMinutes"') && form.contains('required')
        (form =~ /<option value="60"\s+selected="selected">1 h<\/option>/).find()
        form.contains('<option value="90">1.5 h</option>')
        form.contains('<option value="120">2 h</option>')
        form.contains('<option value="150">2.5 h</option>')
        !form.contains('value=""')
    }

    def "a duration creation stores the preset and the cards ALWAYS show the planned end (BV-053/056)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        when: "a 90-minute match on the aggregate form (16:00Z = 18:00 venue)"
        aggregatePost("admin-1", [
                teamId: teamId,
                startDate: "2026-09-05",
                startTime: "18:00",
                closesPreset: "KICKOFF",
                label: "Timed game",                durationMinutes: "90"])
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match created."))
        then: "the exact duration is stored"
        jdbc.queryForObject("SELECT duration_minutes FROM matches", Integer.class) == 90
        and: "the card shows both endpoints with their canonical instants and no duration suffix"
        def page = matchesHome("admin-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('<time data-match-start datetime="2026-09-05T16:00:00Z">Sat, Sep 5, 2026, 18:00</time>')
        page.contains('<time data-match-end datetime="2026-09-05T17:30:00Z">19:30</time>')
        !page.contains('(1.5 h)')
    }

    def "the form defaults to the FIRST preset and no Play option exists (BV-056)"() {
        given: "a team so the admin creation form renders"
        teamIdOf("admin-1", "FC Dynamo")
        when: "a fresh form (no draft)"
        def page = matchesHome("admin-1")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then:
        def form = page.substring(page.indexOf('id="matchDuration"'),
                page.indexOf('</select>', page.indexOf('id="matchDuration"')))
        !form.contains('value=""')
        (form =~ /value="60"\s+selected="selected"/).find()
        !page.contains("Play (open-ended)")
    }

    def "an out-of-config duration re-renders the draft with the duration hint (BV-055)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        when: "45 minutes is not a generated preset"
        def failedPost = aggregatePost("admin-1", [
                teamId: teamId,
                startDate: "2026-09-05",
                startTime: "18:00",
                closesPreset: "KICKOFF",
                label: "Odd game",
                durationMinutes: "45"])
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the typed draft survives AND the duration field carries its hint"
        def page = mvc.perform(get("/matches").with(JwtSupport.account("admin-1"))
                .session(failedPost.request.session))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains('value="Odd game"')
        page.contains("durationMinutes must be one of the configured presets "
                + "[60, 90, 120, 150]")
        and: "nothing was created"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    // --- voters bar (BV-109 UI part) ------------------------------------------

    def "the voters bar renders EVERY active threshold with ticks, captions and visible timestamps; the countdown chip sits within 24 h (BV-109 UI part)"() {
        given: "two matches with two voters each — one close beyond 24 h, one within"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "member-2", teamId)
        def farMatch = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        def nearMatch = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:30:00Z","durationMinutes":60}')
        [farMatch, nearMatch].each { id ->
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + id + "/ballot")
                    .with(JwtSupport.account("member-1"))).andExpect(status().isCreated())
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + id + "/ballot")
                    .with(JwtSupport.account("member-2"))).andExpect(status().isCreated())
        }
        when:
        def page = teamMatchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "one tick per ACTIVE preset — the scale ends at the largest (12)"
        page.count('class="vmark"') == 4
        page.count('left:calc(100% - 1px)') == 4
        and: "the meter row counts below the first threshold"
        page.count("2 voted · 8 more locks the match") == 2
        and: "the far close shows the quiet caption — size resolves at close"
        page.contains("Size resolves at close: 10 or 12")
        and: "the meter carries the honest summary, not color alone"
        page.count('aria-label="2 votes — the scale runs to 12 players."') == 2
        page.count("Thresholds: 10 players not met yet; 12 players not met yet.") == 2
        and: "the vote-time roster: caption + a visible timestamp per voter"
        page.count("Who’s in (2) — ordered by vote time") == 2
        page.count("<li class=\"voter\"") == 4
        page.count(">voted ") == 4
        and: "the near close sits within 24 h — the server-rendered countdown chip"
        page.contains("closes in 8 h 30 m")
        and: "no waiting list below the smallest preset"
        !page.contains("Waiting list")
    }

    def "SOFT_LOCKED renders the locked pill, the lock banner, the waiting queue strip and the over-voting note (BV-109 UI part)"() {
        given: "11 voters with a soft-locked ballot, close within 24 h"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..11).each { addMember("admin-1", "voter-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:30:00Z","durationMinutes":60}')
        (1..11).each {
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account("voter-" + it))).andExpect(status().isCreated())
        }
        jdbc.update("UPDATE matches SET ballot_state = 'SOFT_LOCKED' WHERE id = ?",
                UUID.fromString(matchId))
        when:
        def page = teamMatchesPage("voter-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the eye-catching treatment: filled pill + accent banner"
        page.contains('class="status-pill status-soft"')
        page.contains("On — locked in")
        page.contains("Quorum reached — the match is on.")
        and: "the meter row restates the squad/queue split (the close capture's)"
        page.contains("11 voted · first 10 play · 1 waiting")
        page.contains("Waiting list (1):")
        page.contains('class="wt-pill"')
        and: "the voter hint carries the honest return-to-OPEN rule"
        page.contains("the ballot returns to OPEN only if the count falls below 10")
        and: "the countdown chip still renders"
        page.contains("closes in 8 h 30 m")
    }

    def "CLOSED still-DRAFT: the frozen note, no vote forms, and the admin fill-in confirm resolves the roster to exactly one preset (copy matrix)"() {
        given: "a match whose close passed with 8 voters (no quorum) + one bench member"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T16:00:00Z","closesPreset":"TWENTY_FOUR_HOURS","durationMinutes":90}')
        (1..8).each { addMember("admin-1", "closer-" + it, teamId) }
        // The close time has already passed — voting is honestly closed, so
        // the captured ballots are seeded and the close worker settles the
        // ballot through its supported tick (a close RECORD is the fill-in
        // path's precondition).
        (1..8).each {
            seedBallot(matchId, myProfileIdOf("closer-" + it, teamId))
        }
        def bench = registerMember("admin-1", teamId, "Bench Player")
        closeJobs.runDue()
        when: "the admin opens the page after the close time"
        def page = teamMatchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the closed copy + NO vote affordances + the fill-in disclosure"
        page.contains('class="status-pill status-closed"')
        page.contains("without a quorum")
        page.contains("Captured roster (8)")
        !page.contains(matchId + "/vote")
        page.contains("Admin — confirm with fill-in")
        page.contains("Bench Player")
        and: "a plain member sees the closed panel WITHOUT the admin disclosure"
        def memberPage = teamMatchesPage("closer-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        !memberPage.contains("Admin — confirm with fill-in")
        !memberPage.contains(matchId + "/vote")
        when: "a WRONG total is posted and honestly rejected"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("guests", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error",
                        "The fill-in roster must reach exactly one active preset."))
        and: "the all-or-nothing POST fills the missing teammate + guest — exactly 10"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("additionalMembers", bench)
                .param("guests", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Match confirmed."))
        then:
        jdbc.queryForObject("SELECT status FROM matches WHERE id = ?", String.class,
                UUID.fromString(matchId)) == "CONFIRMED"
        jdbc.queryForObject("SELECT confirmed_size FROM matches WHERE id = ?", Integer.class,
                UUID.fromString(matchId)) == 10
    }

    def "CONFIRMED: the honest locked note and NO opt-out affordance (copy matrix)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def confirmedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')
        seedBallot(confirmedId, myProfileIdOf("member-1", teamId))
        seedConfirmation(confirmedId)
        when:
        def page = teamMatchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the retired reopen hint and the opt-out form are GONE — the server rejects opt-out on a confirmed match (VOTING_CLOSED)"
        page.contains("You’re in — the squad is locked until kick-off.")
        !page.contains(confirmedId + "/opt-out")
        !page.contains("reopens voting")
    }

    def "CANCELLED and COMPLETED hide every control and state their immutability (copy matrix)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def cancelledId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","durationMinutes":90}')
        def playedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","durationMinutes":90}')
        def voter = myProfileIdOf("member-1", teamId)
        seedBallot(playedId, voter)
        def partner = registerMember("admin-1", teamId, "Side Player")
        seedBallot(playedId, partner)
        shiftPlayed(playedId)
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + playedId + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":2,"scoreB":1,"sideA":["' + voter + '"],'
                        + '"sideB":["' + partner + '"]}'))
                .andExpect(status().isCreated())
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + cancelledId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
        when:
        def page = teamMatchesPage("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the cancelled row keeps NO controls and states its immutability"
        page.contains('class="status-pill status-cancelled"')
        page.contains("no votes, no confirmation, no result")
        !page.contains(cancelledId + "/vote")
        !page.contains(cancelledId + "/opt-out")
        and: "the played row shows the result as final"
        page.contains("Played — the result is final")
        page.contains("2 : 1")
    }

    // --- result entry: the two-phase confirmed-then-score flow (BV-145…147) --
    // THIN per the webui test policy: invariant-level assertions only (the
    // phases' presence/absence, the honest flashes, routing and read-only
    // storage assertions). State rides SUPPORTED entry points: REST ballots +
    // the close worker's auto-confirm; jdbc shifts are data-time plumbing.

    /** A kicked-off CONFIRMED match past its scheduled end through the
     *  SUPPORTED path: ten REST ballots, the past close instant (data-time
     *  plumbing), the close worker's auto-confirm — no jdbc business
     *  seeding. Returns [matchId, four roster profile ids]. */
    List kickedOffEnded(String teamId) {
        (1..9).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T12:00:00Z","durationMinutes":90}')
        (["admin-1"] + (1..9).collect { "member-" + it }).each { account ->
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account(account)))
                    .andExpect(status().isCreated())
        }
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T18:00:00Z"),
                        java.time.ZoneOffset.UTC),
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T17:00:00Z"),
                        java.time.ZoneOffset.UTC), UUID.fromString(matchId))
        closeJobs.runDue()
        def voters = (["admin-1"] + (1..9).collect { "member-" + it })
                .collect { myProfileIdOf(it, teamId) }
        [matchId, voters.take(4)]
    }

    def "the two-phase flow: Phase L board → confirm → Phase S score → atomic save (BV-145)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC TwoPhase")
        def (matchId, roster) = kickedOffEnded(teamId)
        def replacement = registerMember("admin-1", teamId, "Replacement Player")
        String resultPath = "/teams/${teamId}/matches/${matchId}/result"

        when: "the admin opens the disclosure before any confirmation"
        def page = teamMatchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "Phase L renders the chip board over the SAME native fields"
        def boardForm = page =~ /(?s)<form\b[^>]*data-result-board[^>]*>(.*?)<\/form>/
        boardForm.find()
        boardForm.group(1).contains('name="sideA"') && boardForm.group(1).contains('name="sideB"')
        page.contains('name="guestsA"') && page.contains('name="guestsB"')
        page.contains('data-chip-id')
        page.contains('data-zone="pool"') && page.contains('data-zone="a"') && page.contains('data-zone="b"')
        and: "the two intents render; Prefill is ABSENT without a proposal"
        page.contains('value="confirm"')
        !page.contains('value="prefill"')
        and: "no Phase S, no recorded view yet"
        !page.contains("Lineups confirmed")
        !page.contains("Correct score (score-only)")

        when: "the no-JS confirm posts the staged lineups"
        def confirm = mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result/lineup")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("intent", "confirm")
                .param("sideA", roster[0]).param("sideA", roster[1])
                .param("sideB", roster[2]).param("guestsA", "0").param("guestsB", "0"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        def phaseS = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).flashAttrs(confirm.flashMap))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "Phase S renders from the flash-carried draft — NO durable write yet"
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 0
        phaseS.contains("Lineups confirmed")
        phaseS.contains('name="scoreA"') && phaseS.contains('name="scoreB"')

        when: "the admin returns to lineups after typing scores, replaces a no-show and confirms again"
        def change = mvc.perform(post(resultPath).with(JwtSupport.account("admin-1")).with(csrf())
                .param("intent", "changeLineups").param("scoreA", "3").param("scoreB", "1")
                .param("sideA", roster[0], roster[1]).param("sideB", roster[2]))
                .andExpect(status().is3xxRedirection()).andReturn().flashMap.resultDraft
        def reconfirmedFlash = mvc.perform(post(resultPath + "/lineup")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", change.scoreA()).param("scoreB", change.scoreB())
                .param("sideA", roster[0], replacement).param("sideB", roster[2], roster[3])
                .param("guestsA", "1e0").param("guestsB", "1.0"))
                .andExpect(status().is3xxRedirection()).andReturn().flashMap
        def reconfirmed = reconfirmedFlash.resultDraft
        def scoreForm = mvc.perform(get("/teams/${teamId}/matches")
                .with(JwtSupport.account("admin-1")).flashAttrs(reconfirmedFlash))
                .andExpect(status().isOk()).andReturn().response.contentAsString
        then:
        !change.confirmed()
        reconfirmed.confirmed()
        [reconfirmed.scoreA(), reconfirmed.scoreB()] == ["3", "1"]
        reconfirmed.sideA() == [roster[0], replacement]
        ["guestsA", "guestsB"].every { field ->
            (scoreForm =~ /<input\b(?=[^>]*\bname="${field}")(?=[^>]*\btype="hidden")(?=[^>]*\bvalue="1")[^>]*>/).find()
        }

        when: "a score outside the integer contract reaches the server"
        def malformedScore = mvc.perform(post(resultPath)
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", "2147483648").param("scoreB", "1")
                .param("sideA", roster[0], replacement).param("sideB", roster[2], roster[3])
                .param("guestsA", "1").param("guestsB", "1"))
                .andExpect(status().is3xxRedirection()).andExpect(flash().attributeExists("error"))
                .andReturn().flashMap.resultDraft
        then: "the score and lineup remain staged rather than returning a binding error"
        malformedScore.scoreA() == "2147483648"
        malformedScore.sideA() == reconfirmed.sideA()
        mvc.perform(get("/api${resultPath}").with(JwtSupport.account("admin-1")))
                .andExpect(status().isNotFound())

        when: "the save posts the COMPLETE result once"
        mvc.perform(post(resultPath)
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("intent", "save")
                .param("scoreA", "3").param("scoreB", "1")
                .param("sideA", roster[0], replacement).param("sideB", roster[2], roster[3])
                .param("guestsA", "1").param("guestsB", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Result recorded."))
        then: "the atomic save exposes the confirmed sides, guests and score at the result API"
        mvc.perform(get("/api${resultPath}").with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.scoreA').value(3)).andExpect(jsonPath('$.scoreB').value(1))
                .andExpect(jsonPath('$.guestsA').value(1)).andExpect(jsonPath('$.guestsB').value(1))
                .andExpect(jsonPath('$.sideA[*].profileId').value(containsInAnyOrder(roster[0], replacement)))
                .andExpect(jsonPath('$.sideB[*].profileId').value(containsInAnyOrder(roster[2], roster[3])))

        when: "the page re-renders the recorded view"
        def recorded = teamMatchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the recorded presentation: score + the score-only edit + the two-step delete"
        recorded.contains("Result recorded.")
        recorded.contains('class="result-score"')
        recorded.contains("Correct score (score-only)")
        recorded.contains("Delete result")
        and: "no Phase L board anymore"
        !recorded.contains('data-result-board')
    }

    def "a failed confirm re-renders the typed draft all-or-nothing (BV-145/146)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Draft")
        def (matchId, roster) = kickedOffEnded(teamId)

        when: "side B is empty and a guest counter exceeds the bound"
        def failed = mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result/lineup")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("intent", "confirm")
                .param("sideA", roster[0]).param("sideA", roster[1])
                .param("guestsA", "11"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error",
                        "Guests on side A exceed the match size — at most 10 per side."))
                .andExpect(flash().attributeExists("resultDraft"))
                .andReturn()
        def page = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).flashAttrs(failed.flashMap))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the draft re-renders Phase L (board back) with the honest per-side hints"
        page.contains('data-result-board')
        page.contains("Guests on side A exceed the match size")
        page.contains("Side B is empty — assign at least one player or guest.")
        and: "Phase S is not reachable from an unconfirmed draft"
        !page.contains("Lineups confirmed")
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 0

        when: "a duplicate across sides is rejected honestly"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result/lineup")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("intent", "confirm")
                .param("sideA", roster[0]).param("sideB", roster[0])
                .param("guestsA", "0").param("guestsB", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error",
                        "A player appears more than once in the sides."))
        then:
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 0
    }

    def "lineup confirmation preserves the draft but rejects invalid guests and duplicates within a side"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Invalid Lineup")
        def (matchId, roster) = kickedOffEnded(teamId)
        String path = "/teams/${teamId}/matches/${matchId}/result/lineup"
        def invalidSides = "The recorded sides are invalid — pick the participants from the frozen roster."

        expect:
        [
                ["-1", [roster[0]], invalidSides],
                ["2147483648", [roster[0]], invalidSides],
                ["0", [roster[0], roster[0]], "A player appears more than once in the sides."]
        ].each { guests, sideA, error ->
            def draft = mvc.perform(post(path).with(JwtSupport.account("admin-1")).with(csrf())
                    .param("sideA", sideA as String[]).param("sideB", roster[1])
                    .param("guestsA", guests).param("scoreA", "2"))
                    .andExpect(status().is3xxRedirection()).andExpect(flash().attribute("error", error))
                    .andReturn().flashMap.resultDraft
            assert !draft.confirmed()
            assert draft.guestsA() == guests
            assert draft.sideA() == sideA
            assert draft.scoreA() == "2"
        }
    }

    def "before the scheduled end the entry is blocked — the earliest write stays there (BV-145)"() {
        given: "a kicked-off CONFIRMED match whose scheduled end (10:30Z) is still ahead of the fixed 10:00Z clock — the supported path"
        def teamId = teamIdOf("admin-1", "FC NotEnded")
        (1..9).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T12:00:00Z","durationMinutes":120}')
        (["admin-1"] + (1..9).collect { "member-" + it }).each { account ->
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account(account)))
                    .andExpect(status().isCreated())
        }
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-09-01T08:30:00Z"),
                        java.time.ZoneOffset.UTC),
                java.time.OffsetDateTime.ofInstant(java.time.Instant.parse("2026-09-01T08:00:00Z"),
                        java.time.ZoneOffset.UTC), UUID.fromString(matchId))
        closeJobs.runDue()
        def roster = (["admin-1", "member-1"]).collect { myProfileIdOf(it, teamId) }

        expect: "the blocked note renders instead of the form"
        def page = teamMatchesPage("admin-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        page.contains("Results open at the scheduled end")
        !page.contains('data-result-board')
        !page.contains('name="scoreA"')
        and: "an early write is still the server's honest rejection"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", "1").param("scoreB", "0")
                .param("sideA", roster[0]).param("sideB", roster[1]))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error",
                        "The match has not reached its scheduled end — results open at the scheduled end."))
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 0
    }

    def "the recorded view: version-guarded edit keeps the typed score on conflict; two-step delete (BV-147)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Recorded")
        def (matchId, roster) = kickedOffEnded(teamId)
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", "2").param("scoreB", "1")
                .param("sideA", roster[0]).param("sideA", roster[1])
                .param("sideB", roster[2]).param("guestsA", "0").param("guestsB", "0"))
                .andExpect(status().is3xxRedirection())

        when: "a raced edit (stale version) is posted"
        def raced = mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result/edit")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team")
                .param("scoreA", "9").param("scoreB", "9").param("version", "99"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("error",
                        "The result was modified in the meantime — reload and retry."))
                .andExpect(flash().attributeExists("scoreDraft"))
                .andReturn()
        def page = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1")).flashAttrs(raced.flashMap))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        then: "the edit form re-renders (typed score kept); the stored result is unchanged"
        (page =~ /<input\b(?=[^>]*\bname="scoreA")(?=[^>]*\bvalue="9")[^>]*>/).find()
        (page =~ /<input\b(?=[^>]*\bname="scoreB")(?=[^>]*\bvalue="9")[^>]*>/).find()
        jdbc.queryForObject("SELECT score_a FROM match_results WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 2

        when: "the correct-version edit succeeds"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result/edit")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", "4").param("scoreB", "2").param("version", "0"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message", "Result recorded."))
        then: "only the score changed — the sides and their contribution stay"
        jdbc.queryForObject("SELECT score_a FROM match_results WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 4
        jdbc.queryForObject("SELECT count(*) FROM result_sides WHERE result_id = "
                + "(SELECT id FROM match_results WHERE match_id = ?)",
                Integer.class, UUID.fromString(matchId)) == 3

        when: "the two-step delete (the open danger details is step one; the submit step two)"
        mvc.perform(post("/teams/" + teamId + "/matches/" + matchId + "/result/delete")
                .with(JwtSupport.account("admin-1")).with(csrf()).param("back", "team"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("message",
                        "Result deleted — its standings contribution is reversed."))
        then: "the result is gone and the completed match does not offer a new one"
        jdbc.queryForObject("SELECT count(*) FROM match_results WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 0
        !teamMatchesPage("admin-1", teamId).andExpect(status().isOk())
                .andReturn().response.contentAsString.contains("/matches/${matchId}/result/lineup")
    }
}
