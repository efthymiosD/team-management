package com.decoupledx.teammanagement.match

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL: the confirmation
 * lifecycle — the INCLUSIVE lazy quorum auto-confirm, the admin manual
 * confirm below size incl. past-close, the idempotent re-confirm and the
 * authorization/kick-off gates.
 */
@AutoConfigureMockMvc
class MatchConfirmationIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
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
        def rawToken = json.readTree(body).get("rawToken").textValue()
        mvc.perform(post("/api/teams/" + teamId + "/join/" + rawToken)
                .with(JwtSupport.account(memberAccount)))
                .andExpect(status().isCreated())
    }

    String registerMember(String adminAccount, String teamId, String fullName) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+48 600 000 000"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("profileId").textValue()
    }

    String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    def optIn(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
    }

    def confirm(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account(account)))
    }

    def changeTeamSize(String account, String teamId, String matchId, int size) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/team-size")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content('{"requiredTeamSize":' + size + '}'))
    }

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    /** Registers count members and records their opt-ins (as the domain would). */
    void seedOptIns(String adminAccount, String teamId, String matchId, int count) {
        for (int i in 1..count) {
            def profileId = registerMember(adminAccount, teamId, "Player " + i)
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, now())",
                    UUID.fromString(matchId), UUID.fromString(profileId))
        }
    }

    /** Stamps the confirmation with a KNOWN instant (as a previous state). */
    void seedConfirmation(String matchId, String source, Instant confirmedAt) {
        jdbc.update("UPDATE matches SET confirmed_at = ?, confirmation_source = ? WHERE id = ?",
                OffsetDateTime.ofInstant(confirmedAt, ZoneOffset.UTC), source,
                UUID.fromString(matchId))
    }

    /** Simulates the clock advancing past kick-off (past matches can
     *  only exist by creating future + shifting — the domain rejects the past). */
    void shiftToPast(String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "the size-th opt-in confirms at the inclusive boundary; further opt-ins are rejected"() {
        given: "a size-10 match with nine opt-ins in"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "late-member", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, matchId, 9)

        expect: "the 10th opt-in lands AND confirms lazily (source QUORUM)"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.myBallot').value(true))
                .andExpect(jsonPath('$.participantCount').value(10))
                .andExpect(jsonPath('$.confirmed').value(true))
                .andExpect(jsonPath('$.confirmationSource').value("QUORUM"))
        and: "the lazy stamp is persisted at the clock instant"
        jdbc.queryForObject("SELECT confirmed_at FROM matches WHERE id = ?", OffsetDateTime.class,
                UUID.fromString(matchId)).toInstant() == Instant.parse("2026-09-01T10:00:00Z")
        jdbc.queryForObject("SELECT confirmation_source FROM matches WHERE id = ?", String.class,
                UUID.fromString(matchId)) == "QUORUM"
        and: "a further opt-in is the honest already-confirmed conflict; count stays"
        optIn("late-member", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_ALREADY_CONFIRMED"))
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 10
    }

    def "manual confirm works below size, window open AND past close"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def openMatchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def pastCloseMatchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","closesAt":"2026-08-31T09:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        expect: "admin confirm below the required size, window open"
        confirm("admin-1", teamId, openMatchId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.confirmed').value(true))
                .andExpect(jsonPath('$.confirmationSource').value("MANUAL"))
        and: "opt-ins are now rejected while the window is open"
        optIn("member-1", teamId, openMatchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_ALREADY_CONFIRMED"))
        and: "a past-close UNCONFIRMED match can still be confirmed"
        confirm("admin-1", teamId, pastCloseMatchId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.confirmed').value(true))
                .andExpect(jsonPath('$.confirmationSource').value("MANUAL"))
        jdbc.queryForObject("SELECT confirmed_at IS NOT NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(pastCloseMatchId))
    }

    def "re-confirm is idempotent and never overwrites the source"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedConfirmation(matchId, "QUORUM", Instant.parse("2026-08-31T08:00:00Z"))

        when: "a manual confirm on the QUORUM-confirmed match"
        confirm("admin-1", teamId, matchId)
        then: "200 — unchanged state, the source stays QUORUM"
        jdbc.queryForObject("SELECT confirmed_at FROM matches WHERE id = ?", OffsetDateTime.class,
                UUID.fromString(matchId)).toInstant() == Instant.parse("2026-08-31T08:00:00Z")
        jdbc.queryForObject("SELECT confirmation_source FROM matches WHERE id = ?", String.class,
                UUID.fromString(matchId)) == "QUORUM"

        when: "a re-confirm on a MANUALLY-confirmed match"
        seedConfirmation(matchId, "MANUAL", Instant.parse("2026-09-01T09:00:00Z"))
        confirm("admin-1", teamId, matchId)
        then:
        jdbc.queryForObject("SELECT confirmed_at FROM matches WHERE id = ?", OffsetDateTime.class,
                UUID.fromString(matchId)).toInstant() == Instant.parse("2026-09-01T09:00:00Z")
        jdbc.queryForObject("SELECT confirmation_source FROM matches WHERE id = ?", String.class,
                UUID.fromString(matchId)) == "MANUAL"
    }

    def "confirm and size changes are admin-only, teammates-only, honest about unknowns"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        expect: "a plain member is inside the team but not an admin"
        confirm("member-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        changeTeamSize("member-1", teamId, matchId, 12)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        and: "a non-member is rejected"
        confirm("outsider-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "an unknown match is a 404 for the admin"
        confirm("admin-1", teamId, UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("MATCH_NOT_FOUND"))
        changeTeamSize("admin-1", teamId, UUID.randomUUID().toString(), 12)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("MATCH_NOT_FOUND"))
    }

    def "confirm and size changes are MATCH_KICKED_OFF after kick-off"() {
        given: "a match whose kick-off is in the past (fixed clock)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        shiftToPast(matchId)

        expect:
        confirm("admin-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        changeTeamSize("admin-1", teamId, matchId, 12)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        and: "nothing changed"
        jdbc.queryForObject("SELECT confirmed_at IS NULL AND required_team_size = 10 "
                + "FROM matches WHERE id = ?", Boolean.class, UUID.fromString(matchId))
    }
}
