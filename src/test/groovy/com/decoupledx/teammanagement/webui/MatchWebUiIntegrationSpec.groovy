package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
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
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+48 600 000 000"}'))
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
        jdbc.update("UPDATE matches SET confirmed_at = now(), confirmation_source = 'QUORUM' "
                + "WHERE id = ?", UUID.fromString(matchId))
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
    def completeProfile(String account) {
        mvc.perform(post("/players/me/profile").with(JwtSupport.account(account))
                .with(csrf()).param("fullName", "Test Player")
                .param("phone", "+48 600 000 000").param("preferredPosition", "GK"))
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
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def confirmedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedBallot(confirmedId, myProfileIdOf("member-1", teamId))
        seedConfirmation(confirmedId)
        def closedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T16:00:00Z","closesPreset":"TWENTY_FOUR_HOURS","requiredTeamSize":10,"durationMinutes":90}')
        def startedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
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
        expect: "the enforced entry: day select + slot select + preset radios; 10 preselected"
        formPage.contains('name="startDate"')
        formPage.contains('name="startTime"')
        formPage.contains('name="closesPreset" value="KICKOFF" checked')
        formPage.contains('name="requiredTeamSize" value="10" checked')
        formPage.contains('name="requiredTeamSize" value="15" disabled')
        formPage.contains("Coming later")
        formPage.contains('data-venue-zone="Europe/Warsaw"')
        and: "the duration select renders visible labels for the configured presets"
        formPage.contains('id="matchDuration"') && formPage.contains('name="durationMinutes"')
        formPage.indexOf('id="matchDuration"') < formPage.indexOf('id="matchCloseLegend"')
        (formPage =~ /<option value="60"\s+selected="selected">1 h<\/option>/).find()
        formPage.contains('<option value="150">2.5 h</option>')

        when: "a valid no-JS submit (18:00 Warsaw = 16:00Z, KICKOFF default)"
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
                requiredTeamSize: "10", durationMinutes: "90"])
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
                requiredTeamSize: "10", durationMinutes: "90"])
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
                label: "Forbidden team game",
                requiredTeamSize: "10", durationMinutes: "90"])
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
                label: "Aggregate game",
                requiredTeamSize: "10", durationMinutes: "90"])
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
                startTime: "18:00",
                requiredTeamSize: "10",
                durationMinutes: "90",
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
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        createdMatchId("admin-2", teamB,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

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
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        createdMatchId("admin-2", teamB,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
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
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def earliest = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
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
                '{"startsAt":"2026-09-09T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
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
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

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
        completeProfile("voter-1")
        completeProfile("viewer-1")
        def voter = myProfileIdOf("voter-1", teamId)
        jdbc.update("UPDATE player_profiles SET full_name = ?, photo_path = ? WHERE id = ?",
                "Visible Voter", "/uploads/roster-example.png", UUID.fromString(voter))
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def second = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def path = "/teams/${teamId}/matches/${second}"
        def profileLink = "/teams/${teamId}/members/${voter}"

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
        viewerPage.contains("Who’s in (1)")
        viewerPage.contains('href="' + profileLink + '"')
        viewerPage.contains('src="/uploads/roster-example.png"')
        viewerPage.contains("Visible Voter") && viewerPage.contains("Goalkeeper")
        !viewerPage.contains("+48 600 000 000")

        when: "the voter opts out"
        mvc.perform(post(path + "/opt-out").with(JwtSupport.account("voter-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
        then:
        !teamMatchesPage("viewer-1", teamId).andExpect(status().isOk())
                .andReturn().response.contentAsString.contains("Visible Voter")

        when: "the match starts with five recorded opt-ins, including a removed teammate"
        seedBallot(second, voter)
        (1..4).each { index ->
            seedBallot(second, registerMember("admin-1", teamId, "Roster Player ${index}"))
        }
        mvc.perform(delete(profileLink.replaceFirst("/teams", "/api/teams"))
                .with(JwtSupport.account("admin-1"))).andExpect(status().isNoContent())
        shiftToPast(second)
        def past = teamMatchesPage("viewer-1", teamId).andExpect(status().isOk())
                .andReturn().response.contentAsString
        then:
        (1..4).every { index -> past.contains("Roster Player ${index}") }
        past.contains("Visible Voter")
        !past.contains('href="' + profileLink + '"')
        !past.contains('src="/uploads/roster-example.png"')
    }

    def "the aggregate falls back to a venue-local range with the match date's UTC offset"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-12-05T16:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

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
                .with(csrf()).param("fullName", "Incomplete One").param("phone", "+48 600 000 000").param("preferredPosition", "GK"))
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
                label: "Raced game",
                requiredTeamSize: "10", durationMinutes: "90"])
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

    def "size change from the aggregate row preserves the filter in the redirect"() {
        given:
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamA)
        def matchId = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        when: "the admin (viewing team A filtered) changes the size"
        mvc.perform(post("/teams/" + teamA + "/matches/" + matchId + "/team-size")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("size", "12").param("team", teamA))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/matches?team=" + teamA))
                .andExpect(flash().attribute("message",
                        "Required size changed to 12 — 0 / 12 in, so voting reopens until the close time."))
        then:
        jdbc.queryForObject("SELECT required_team_size = 12 FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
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
                label: "Timed game",
                requiredTeamSize: "10",
                durationMinutes: "90"])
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
                requiredTeamSize: "10",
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
}
