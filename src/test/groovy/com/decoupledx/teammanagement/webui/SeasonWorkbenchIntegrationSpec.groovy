package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box webui workbench: the admin season-end control (relocated to the
 * LEADERBOARD page, OQ-4 — flash hand-off, honest conflicts, non-admin
 * absence) and the result-entry disclosure on kicked-off match rows
 * (record → the row reflects; failure → the draft; non-admin absence).
 * Webui-bound halves of BV-047/048/056.
 */
@AutoConfigureMockMvc
class SeasonWorkbenchIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("player_preferred_positions", "player_profiles", "team_memberships",
                "team_invites", "teams")
    }

    // --- fixtures ----------------------------------------------------------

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

    List<String> seedOptIns(String adminAccount, String teamId, String matchId, int count) {
        (1..count).collect { i ->
            def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                    .with(JwtSupport.account(adminAccount))
                    .contentType("application/json")
                    .content('{"fullName":"Player ' + i + '","preferredPositions":["GK"],"phone":"+486000000' + i + '"}'))
                    .andExpect(status().isCreated())
                    .andReturn().response.contentAsString
            def profileId = json.readTree(body).get("profileId").textValue()
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, ?)", UUID.fromString(matchId), UUID.fromString(profileId),
                    OffsetDateTime.ofInstant(Instant.parse("2026-08-28T1" + (i - 1) + ":00:00Z"),
                            ZoneOffset.UTC))
            profileId
        }
    }

    String createdMatchId(String adminAccount, String teamId) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:30:00Z","durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    void kickOff(String adminAccount, String teamId, String matchId) {
        // Test-time clock shift plus the CONFIRMED stamp the finalize guard
        // requires (a kicked-off played match is a confirmed one).
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ?, "
                + "status = 'CONFIRMED', ballot_state = 'CLOSED', confirmed_at = ?, "
                + "confirmation_source = 'AUTO', confirmed_size = 10 WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-29T18:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(adminAccount)))
                .andExpect(status().isOk())
    }

    List<String> kickedOffMatch(String adminAccount, String teamId) {
        def matchId = createdMatchId(adminAccount, teamId)
        def optIns = seedOptIns(adminAccount, teamId, matchId, 2)
        kickOff(adminAccount, teamId, matchId)
        [matchId, optIns[0], optIns[1]]
    }

    void completeProfile(String account) {
        mvc.perform(post("/players/me/profile").with(JwtSupport.account(account))
                .with(csrf()).param("fullName", "Test Player")
                .param("phone", "+48600000000").param("preferredPosition", "GK"))
                .andExpect(status().is3xxRedirection())
    }

    def teamPage(String account, String teamId) {
        mvc.perform(get("/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk())
    }

    /** The season-end control's page: relocated to the leaderboard (OQ-4). */
    def leaderboardPage(String account, String teamId) {
        mvc.perform(get("/teams/" + teamId + "/leaderboard").with(JwtSupport.account(account)))
                .andExpect(status().isOk())
    }

    // --- scenarios ---------------------------------------------------------

    def "the admin sees and uses the season-end control; the flash restates the hand-off (BV-047 webui)"() {
        given: "a team with an open Season 1 (created by a recorded result)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def match = kickedOffMatch("admin-1", teamId)
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                ).andExpect(status().isCreated())
        expect: "the control renders for the admin (on the relocated leaderboard page)"
        def page = leaderboardPage("admin-1", teamId).andReturn().response.contentAsString
        page.contains("seasons/end") && page.contains("End season")
        and: "the team page renders the leaderboard entry link but NO season-end form"
        def teamPageHtml = teamPage("admin-1", teamId).andReturn().response.contentAsString
        teamPageHtml.contains("/teams/" + teamId + "/leaderboard")
        !teamPageHtml.contains("seasons/end")
        when: "the admin ends the season through the control"
        def post = mvc.perform(post("/teams/" + teamId + "/seasons/end")
                .with(JwtSupport.account("admin-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the flash restates the hand-off"
        def flash = post.request.session.getAttributeNames().findAll().collect {
            post.request.session.getAttribute(it) }.join(" ")
        flash.contains("Season 1 ended") && flash.contains("Season 2 is now open")
        and: "the control still renders (Season 2 is open)"
        leaderboardPage("admin-1", teamId).andReturn().response.contentAsString
                .contains("End season")
    }

    def "the season-end control is admins-only and the honest conflict flashes (BV-047 webui)"() {
        given: "a team with an open season and a plain member"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def match = kickedOffMatch("admin-1", teamId)
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                ).andExpect(status().isCreated())
        expect: "the member's leaderboard page never renders the control"
        !leaderboardPage("member-1", teamId).andReturn().response.contentAsString
                .contains("seasons/end")
        when: "the member posts anyway — the honest gate"
        def memberPost = mvc.perform(post("/teams/" + teamId + "/seasons/end")
                .with(JwtSupport.account("member-1")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the flash carries the translated admin conflict"
        def memberFlash = memberPost.request.session.getAttributeNames().findAll().collect {
            memberPost.request.session.getAttribute(it) }.join(" ")
        memberFlash.contains("Only team administrators may perform this action")
        and: "a team with NO season at all flashes the honest already-ended conflict"
        def bareTeamId = teamIdOf("admin-2", "Other Squad")
        def secondPost = mvc.perform(post("/teams/" + bareTeamId + "/seasons/end")
                .with(JwtSupport.account("admin-2")).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        def secondFlash = secondPost.request.session.getAttributeNames().findAll().collect {
            secondPost.request.session.getAttribute(it) }.join(" ")
        secondFlash.contains("The season has already ended")
    }

    def "the result-entry disclosure records via the page; the row reflects the outcome (BV-048 webui)"() {
        given: "a kicked-off match with a two-player snapshot"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def match = kickedOffMatch("admin-1", teamId)
        when: "the admin records through the disclosure"
        def post = mvc.perform(post("/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", "3").param("scoreB", "1")
                .param("sideA", match[1]).param("sideB", match[2])
                .param("back", "team"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the flash confirms; the stored result echoes"
        def flash = post.request.session.getAttributeNames().findAll().collect {
            post.request.session.getAttribute(it) }.join(" ")
        flash.contains("Result recorded.")
        jdbc.queryForObject(
                "SELECT score_a FROM match_results WHERE match_id = ?",
                Integer.class, UUID.fromString(match[0])) == 3
        jdbc.queryForObject("SELECT count(*) FROM result_sides WHERE result_id = "
                + "(SELECT id FROM match_results WHERE match_id = ?)",
                Integer.class, UUID.fromString(match[0])) == 2
    }

    def "a failed result entry re-renders the typed draft (input preservation)"() {
        given: "a kicked-off match"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def match = kickedOffMatch("admin-1", teamId)
        when: "the SAME player appears on both sides — the honest duplicate conflict"
        def post = mvc.perform(post("/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1")).with(csrf())
                .param("scoreA", "2").param("scoreB", "2")
                .param("sideA", match[1]).param("sideB", match[1])
                .param("back", "team"))
                .andExpect(status().is3xxRedirection())
                .andReturn()
        then: "the draft rides the flash — the scores re-mark"
        def flash = post.request.session.getAttributeNames().findAll().collect {
            post.request.session.getAttribute(it) }.join(" ")
        flash.contains("A player appears more than once in the sides")
        flash.contains("resultDraft")
    }

    def "the result-entry disclosure is admins-only (BV-048 webui)"() {
        given: "a kicked-off match and a plain member"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def match = kickedOffMatch("admin-1", teamId)
        expect: "the member's matches page never renders the disclosure"
        completeProfile("member-1")
        def page = mvc.perform(get("/teams/" + teamId + "/matches")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        !page.contains('name="sideA"')
        and: "the member's POST is the honest admin conflict"
        mvc.perform(post("/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("member-1")).with(csrf())
                .param("scoreA", "3").param("scoreB", "1")
                .param("sideA", match[1]).param("sideB", match[2]))
                .andExpect(status().is3xxRedirection())
        jdbc.queryForObject("SELECT count(*) FROM match_results", Integer.class) == 0
    }
}
