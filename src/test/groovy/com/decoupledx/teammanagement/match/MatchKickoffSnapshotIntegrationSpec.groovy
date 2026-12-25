package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL: the kick-off
 * finalization — the first post-kick-off access locks the match
 * and freezes the participant snapshot (ALL opt-ins, confirmation-
 * independent); the snapshot is stable and survives later profile edits.
 * The fixed clock cannot advance, so a live vote history is recorded on a
 * FUTURE match and the row's starts_at/voting_closes_at are then shifted into
 * the past via jdbc (simulating a clock past starts_at).
 */
@AutoConfigureMockMvc
class MatchKickoffSnapshotIntegrationSpec extends PostgresIntegrationSpec {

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

    def optOut(String account, String teamId, String matchId) {
        mvc.perform(delete("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
    }

    def confirm(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account(account)))
    }

    def matchDetail(String account, String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }

    def myMemberRow(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members").find { it.get("mine").booleanValue() }
    }

    /** Registers count members and records their ballots at KNOWN instants. */
    List<String> seedOptIns(String adminAccount, String teamId, String matchId, int count) {
        (1..count).collect { i ->
            def profileId = registerMember(adminAccount, teamId, "Player " + i)
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) "
                    + "VALUES (?, ?, ?)", UUID.fromString(matchId), UUID.fromString(profileId),
                    OffsetDateTime.ofInstant(
                            Instant.parse("2026-08-28T1" + (i - 1) + ":00:00Z"), ZoneOffset.UTC))
            profileId
        }
    }

    /** Simulates the clock advancing past kick-off (fixed-clock harness). */
    void shiftPastKickOff(String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "the first post-kickoff access finalizes: snapshot == all opt-ins, stable"() {
        given: "a never-confirmed match, three opt-ins recorded live, then kick-off passes"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def seeded = seedOptIns("admin-1", teamId, matchId, 2)
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        shiftPastKickOff(matchId)

        when: "the member reads after kick-off"
        def match = matchDetail("member-1", teamId, matchId)
        then: "the match locked and the snapshot is EXACTLY the opt-ins, opt-in order"
        jdbc.queryForObject("SELECT locked_at FROM matches WHERE id = ?", OffsetDateTime.class,
                UUID.fromString(matchId)).toInstant() == Instant.parse("2026-09-01T10:00:00Z")
        !match.get("votingOpen").booleanValue()
        !match.get("confirmed").booleanValue()
        match.get("confirmationSource").isNull()
        def participants = match.get("participants")
        participants.size() == 3
        participants.get(0).get("profileId").textValue() == seeded[0]
        participants.get(0).get("fullName").textValue() == "Player 1"
        participants.get(0).get("votedAt").textValue() == "2026-08-28T10:00:00Z"
        participants.get(1).get("profileId").textValue() == seeded[1]
        participants.get(1).get("fullName").textValue() == "Player 2"
        participants.get(1).get("votedAt").textValue() == "2026-08-28T11:00:00Z"
        participants.get(2).get("votedAt").textValue() == "2026-09-01T10:00:00Z"
        and: "re-reads are stable: one snapshot write, identical rows"
        def again = matchDetail("member-1", teamId, matchId)
        again.get("participants").toString() == participants.toString()
        jdbc.queryForObject(
                "SELECT count(*) FROM match_participant_snapshots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 3
    }

    def "the LIST finalizes kicked-off matches too"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedOptIns("admin-1", teamId, matchId, 2)
        shiftPastKickOff(matchId)

        expect: "the list is the FIRST post-kickoff access — it finalizes"
        def list = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        list.get(0).get("participants").size() == 2
        jdbc.queryForObject("SELECT locked_at IS NOT NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
    }

    def "a removed member's opt-in is in the snapshot with their name (read half)"() {
        given: "a member opts in live and is then removed (claimed profile survives)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        def removedRow = myMemberRow("member-1", teamId)
        def removedProfileId = removedRow.get("profileId").textValue()
        def removedName = removedRow.get("fullName").textValue()
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removedProfileId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())
        shiftPastKickOff(matchId)

        expect: "the admin's post-kickoff read carries the removed member's opt-in"
        def participants = matchDetail("admin-1", teamId, matchId).get("participants")
        participants.size() == 1
        participants.get(0).get("profileId").textValue() == removedProfileId
        participants.get(0).get("fullName").textValue() == removedName
        participants.get(0).get("votedAt").textValue() == "2026-09-01T10:00:00Z"
    }

    def "the snapshot captures the full reopen history; mutations are kicked off"() {
        given: "a live vote history on a future match"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "member-2", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        optIn("member-2", teamId, matchId).andExpect(status().isCreated())
        confirm("admin-1", teamId, matchId).andExpect(status().isOk())
        optOut("member-2", teamId, matchId).andExpect(status().isNoContent())
        optIn("member-2", teamId, matchId).andExpect(status().isCreated())
        shiftPastKickOff(matchId)

        expect: "the snapshot includes the re-opt-in (its final votedAt)"
        def participants = matchDetail("member-1", teamId, matchId).get("participants")
        participants.size() == 2
        participants.get(1).get("votedAt").textValue() == "2026-09-01T10:00:00Z"
        and: "ballot mutations at/after kick-off are MATCH_KICKED_OFF"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        optOut("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
    }

    def "the denormalized name survives later profile edits"() {
        given: "a finalized match with one seeded participant"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def profileId = seedOptIns("admin-1", teamId, matchId, 1)[0]
        shiftPastKickOff(matchId)
        matchDetail("admin-1", teamId, matchId)

        when: "the profile is renamed AFTER the lock"
        jdbc.update("UPDATE player_profiles SET full_name = 'Renamed Person' WHERE id = ?",
                UUID.fromString(profileId))
        then: "the frozen snapshot still shows the lock-time name"
        matchDetail("admin-1", teamId, matchId).get("participants")
                .get(0).get("fullName").textValue() == "Player 1"
    }
}
