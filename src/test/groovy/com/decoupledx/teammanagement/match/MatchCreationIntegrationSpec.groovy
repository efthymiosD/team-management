package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.time.Instant
import java.time.OffsetDateTime

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL (single baseline
 * migration, extended in place pre-release): match creation — the admin gate
 * (team-admin is domain state, never a realm role), the deadline rule
 * (default close == start, exact overrides), the predefined size set and the
 * derived side structure.
 */
@AutoConfigureMockMvc
class MatchCreationIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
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

    /** A real claimed PLAYER member: joins through a fresh one-time invite. */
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

    def performCreate(String account, String teamId, String body) {
        mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(body))
    }

    // --- kick-off slot rules: the venue-zone
    // wall clock is authoritative — default config 10:00–22:00 Europe/Warsaw.

    def "a kick-off on the venue-zone grid inside the window is accepted"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "15:00Z = 17:00 CEST — on-grid, inside 10:00–22:00"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.startsAt').value("2026-09-05T15:00:00Z"))
        jdbc.queryForObject("SELECT starts_at FROM matches", OffsetDateTime.class)
                .toInstant().toString() == "2026-09-05T15:00:00Z"
    }

    def "a venue-zone off-grid kick-off is MATCH_KICK_OFF_NOT_ON_GRID"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "16:15Z = 18:15 CEST — inside the window, off-grid"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T16:15:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_KICK_OFF_NOT_ON_GRID"))
        then: "no match row"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "an on-grid kick-off outside the window is MATCH_KICK_OFF_OUTSIDE_OPENING"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "05:00Z = 07:00 CEST — on-grid, before the 10:00 opening"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T05:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_KICK_OFF_OUTSIDE_OPENING"))
        then: "no match row"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "the window edges are inclusive/exclusive in venue-zone wall clock"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "start == opensAt (10:00 CEST) is INCLUSIVE"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T08:00:00Z","durationMinutes":90,"requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())
        and: "start == closesAt (22:00 CEST) is EXCLUSIVE"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T20:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_KICK_OFF_OUTSIDE_OPENING"))
        and: "beyond the window likewise"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T21:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
        and: "the winter offset resolves the same wall clock one zone-hour later (DST correctness)"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-12-05T16:00:00Z","durationMinutes":90,"requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 2
    }

    // --- scenarios ---------------------------------------------------------

    def "an admin creates a match whose vote closes at match start by default"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when:
        def response = performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","label":null,"durationMinutes":90,"requiredTeamSize":12,"durationMinutes":90}')
                .andExpect(status().isCreated())

        then: "the KICKOFF preset default: close == the start, exact UTC instants"
        response.andExpect(jsonPath('$.id').isNotEmpty())
                .andExpect(jsonPath('$.startsAt').value("2026-09-05T18:00:00Z"))
                .andExpect(jsonPath('$.votingClosesAt').value("2026-09-05T18:00:00Z"))
        and: "the vote is live immediately with nobody in and nothing confirmed"
        response.andExpect(jsonPath('$.votingOpen').value(true))
                .andExpect(jsonPath('$.participantCount').value(0))
                .andExpect(jsonPath('$.myBallot').value(false))
                .andExpect(jsonPath('$.confirmed').value(false))
                .andExpect(jsonPath('$.confirmationSource').value(null))
                .andExpect(jsonPath('$.sideStructure').value("6 v 6"))
                .andExpect(jsonPath('$.requiredTeamSize').value(12))
        and: "the row is persisted unconfirmed, unlocked, with the KICKOFF preset"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
        jdbc.queryForObject("SELECT confirmed_at IS NULL AND locked_at IS NULL "
                + "AND closes_preset = 'KICKOFF' FROM matches", Boolean.class)
    }

    def "voting is live immediately even when kick-off is close"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "created at 10:00 for a 12:00 kick-off — the KICKOFF preset default window is open"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-01T12:00:00Z","durationMinutes":90,"requiredTeamSize":12,"durationMinutes":90}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.votingClosesAt').value("2026-09-01T12:00:00Z"))
                .andExpect(jsonPath('$.votingOpen').value(true))
                .andExpect(jsonPath('$.participantCount').value(0))
    }

    def "only team admins create matches: member/non-member 403, unknown team 404"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)

        expect: "a plain member is NOT_TEAM_ADMIN (a claimed PLAYER)"
        performCreate("member-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        and: "a non-member is NOT_TEAM_MEMBER"
        performCreate("outsider-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "an unknown team is TEAM_NOT_FOUND"
        performCreate("admin-1", UUID.randomUUID().toString(),
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("TEAM_NOT_FOUND"))
        and: "no match row was created by any rejection"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "each close preset resolves exactly and persists"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "each preset — the server resolves close = startsAt − duration"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesPreset":"' + preset + '","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())
        then: "the resolved instant is exact and the preset is the persisted audit"
        jdbc.queryForObject(
                "SELECT count(*) FROM matches WHERE closes_preset = ? AND voting_closes_at = ?",
                Integer.class, preset,
                OffsetDateTime.ofInstant(Instant.parse(closes), ZoneOffset.UTC)) == 1

        where:
        preset              || closes
        "KICKOFF"           || "2026-09-05T18:00:00Z"
        "ONE_HOUR"          || "2026-09-05T17:00:00Z"
        "TWO_HOURS"         || "2026-09-05T16:00:00Z"
        "SIX_HOURS"         || "2026-09-05T12:00:00Z"
        "TWENTY_FOUR_HOURS" || "2026-09-04T18:00:00Z"
    }

    def "an absent preset defaults to KICKOFF and an unknown one is 400 VALIDATION_FAILED"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "absent preset → the KICKOFF default"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90,"requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.votingClosesAt').value("2026-09-05T18:00:00Z"))
        jdbc.queryForObject("SELECT closes_preset FROM matches", String.class) == "KICKOFF"

        when: "an unknown preset value"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesPreset":"YESTERDAY","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
        then: "nothing created"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
    }

    def "a kick-off at or before the server clock is MATCH_KICKOFF_IN_PAST"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        // Fixed clock: 2026-09-01T10:00:00Z.

        when: "strictly in the past"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-01T09:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_KICKOFF_IN_PAST"))
        then: "no match row"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0

        when: "exactly now — equality rejects (de facto unselectable)"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-01T10:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_KICKOFF_IN_PAST"))
        then:
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0

        when: "one second past the clock is accepted"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-01T10:00:01Z","durationMinutes":90,"requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())
        then:
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
    }

    def "each of the four predefined sizes is accepted and echoed"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect:
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":' + players + ',"durationMinutes":90}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.requiredTeamSize').value(players))

        where:
        players << [10, 12, 15, 18]
    }

    def "an out-of-set size is 400 MATCH_TEAM_SIZE_INVALID; a missing size is 422"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "size 11 is outside the option set"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":11,"durationMinutes":90}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_TEAM_SIZE_INVALID"))
        then:
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0

        when: "the size is missing entirely"
        performCreate("admin-1", teamId, '{"startsAt":"2026-09-05T18:00:00Z"}')
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
        then:
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "the side structure is derived per size, never stored"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect:
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":' + players + ',"durationMinutes":90}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.sideStructure').value(structure))

        where:
        players || structure
        10      || "5 v 5"
        12      || "6 v 6"
        15      || "Tournament format — coming later"
        18      || "Tournament format — coming later"
    }

    def "nothing side-related is persisted"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90,"requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())

        expect: "no side/partition columns exist on the matches table"
        jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name = 'matches' AND column_name LIKE '%side%'",
                Integer.class) == 0
    }


    // --- match duration (config presets + open-ended play) -------------------

    /** 15:00Z + the preset minutes — the exact end instant the view derives. */
    private static String endOf(int preset) {
        def end = java.time.Instant.parse("2026-09-05T15:00:00Z")
                .plusSeconds(preset * 60L)
        return end.toString()
    }

    def "each configured duration preset stores the exact end instant (BV-053)"() {
        given: "the default config presets 60/90/120/150"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def presets = [60, 90, 120, 150]
        when:
        presets.each { preset ->
            performCreate("admin-1", teamId,
                    '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":'
                            + preset + '}')
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath('$.durationMinutes').value(preset))
                    .andExpect(jsonPath('$.matchEndInstant').value(endOf(preset)))
        }
        then: "each row carries its exact duration"
        presets.each { preset ->
            jdbc.queryForObject(
                    "SELECT count(*) FROM matches WHERE duration_minutes = " + preset,
                    Integer.class) == 1
        }
        and: "the count of preset rows equals the presets tried"
        jdbc.queryForObject("SELECT count(*) FROM matches WHERE duration_minutes IS NOT NULL",
                Integer.class) == 4
    }


    def "an out-of-config duration is 400 VALIDATION_FAILED listing the options (BV-055)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        when: "45 minutes is NOT a generated preset (60 + 30 steps)"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":45}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
                .andExpect(jsonPath('$.detail').value(
                        "durationMinutes must be one of the configured presets "
                                + "[60, 90, 120, 150]"))
        then: "nothing was created"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }
}
