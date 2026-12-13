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
 * (team-admin is domain state, never a realm role), the D12 deadline rule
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

    // --- scenarios ---------------------------------------------------------

    def "an admin creates a match whose vote closes at match start by default (BV-001)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when:
        def response = performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesAt":null,"label":null,"requiredTeamSize":12}')
                .andExpect(status().isCreated())

        then: "the default close == the start, as exact UTC instants"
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
        and: "the row is persisted unconfirmed, unlocked, without an override"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 1
        jdbc.queryForObject("SELECT confirmed_at IS NULL AND locked_at IS NULL "
                + "AND deadline_override IS NULL FROM matches", Boolean.class)
    }

    def "voting is live immediately even when kick-off is close (BV-004)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "created at 10:00 for a 12:00 kick-off — the default window is open"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-01T12:00:00Z","closesAt":null,"requiredTeamSize":12}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.votingClosesAt').value("2026-09-01T12:00:00Z"))
                .andExpect(jsonPath('$.votingOpen').value(true))
                .andExpect(jsonPath('$.participantCount').value(0))
    }

    def "only team admins create matches: member/non-member 403, unknown team 404 (BV-002)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)

        expect: "a plain member is NOT_TEAM_ADMIN (a claimed PLAYER)"
        performCreate("member-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        and: "a non-member is NOT_TEAM_MEMBER"
        performCreate("outsider-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "an unknown team is TEAM_NOT_FOUND"
        performCreate("admin-1", UUID.randomUUID().toString(),
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("TEAM_NOT_FOUND"))
        and: "no match row was created by any rejection"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 0
    }

    def "an exact close override is honored; == start is the default; after start is rejected (BV-003)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "an override before the start"
        def response = performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesAt":"2026-09-04T09:00:00Z","requiredTeamSize":10}')
                .andExpect(status().isCreated())
        then: "the exact instant is stored AND kept as the audit override"
        response.andExpect(jsonPath('$.votingClosesAt').value("2026-09-04T09:00:00Z"))
        jdbc.queryForObject("SELECT deadline_override FROM matches", OffsetDateTime.class)
                .toInstant() == Instant.parse("2026-09-04T09:00:00Z")

        when: "an override equal to the start (DRV-6)"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.votingClosesAt').value("2026-09-05T18:00:00Z"))
        then:
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 2

        when: "an override AFTER the start"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesAt":"2026-09-05T18:00:01Z","requiredTeamSize":10}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("MATCH_DEADLINE_INVALID"))
        then: "the rejected request created no row"
        jdbc.queryForObject("SELECT count(*) FROM matches", Integer.class) == 2
    }

    def "each of the four predefined sizes is accepted and echoed (BV-019)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect:
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":' + players + '}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.requiredTeamSize').value(players))

        where:
        players << [10, 12, 15, 18]
    }

    def "an out-of-set size is 400 MATCH_TEAM_SIZE_INVALID; a missing size is 422 (BV-019)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when: "size 11 is outside the option set"
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":11}')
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

    def "the side structure is derived per size, never stored (BV-028)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect:
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":' + players + '}')
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.sideStructure').value(structure))

        where:
        players || structure
        10      || "5 v 5"
        12      || "6 v 6"
        15      || "Tournament format — coming later"
        18      || "Tournament format — coming later"
    }

    def "nothing side-related is persisted (BV-028)"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10}')
                .andExpect(status().isCreated())

        expect: "no side/partition columns exist on the matches table"
        jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_name = 'matches' AND column_name LIKE '%side%'",
                Integer.class) == 0
    }
}
