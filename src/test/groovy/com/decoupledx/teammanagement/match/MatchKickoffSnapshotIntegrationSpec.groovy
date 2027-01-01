package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL: the kick-off
 * finalization — the first post-kick-off access of a CONFIRMED match locks
 * it and freezes the participant snapshot (the ballots, vote-time order);
 * the snapshot is stable and survives later profile edits. The fixed clock
 * cannot advance, so live votes are recorded on a FUTURE match whose close
 * already lies behind the clock (TWENTY_FOUR_HOURS preset); the fill-in
 * flow confirms the roster to the preset and the row's starts_at is then
 * shifted into the past via jdbc (a CLOCK shift only — never business
 * state).
 */
@AutoConfigureMockMvc
class MatchKickoffSnapshotIntegrationSpec extends PostgresIntegrationSpec {

    private final java.util.concurrent.atomic.AtomicInteger registerSeq = new java.util.concurrent.atomic.AtomicInteger()

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "match_ballot_closes",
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
        mvc.perform(post("/api/teams/" + teamId + "/join/" + json.readTree(body).get("rawToken").textValue())
                .with(JwtSupport.account(memberAccount)))
                .andExpect(status().isCreated())
    }

    String registerMember(String adminAccount, String teamId, String fullName) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+486000000' + registerSeq.incrementAndGet() + '"}'))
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

    def matchDetail(String account, String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }

    static String pastCloseBody() {
        '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90}'
    }

    /** Confirms the match through the fill-in flow up to the preset. */
    void confirmByFillIn(String adminAccount, String teamId, String matchId, int voters) {
        // time shift ONLY: the close instant moves behind the clock
        jdbc.update("UPDATE matches SET voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-31T18:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        closeJobs.runDue()
        assert matchDetail(adminAccount, teamId, matchId).get("ballotState").textValue() == "CLOSED"
        def fillers = (1..(10 - voters)).collect { registerMember(adminAccount, teamId, "Filler " + it) }
        def payload = '{"additionalMembers":[' + fillers.collect { '"' + it + '"' }.join(",") + '],"guests":0}'
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(payload))
                .andExpect(status().isOk())
    }

    /** Simulates the clock advancing past kick-off (fixed-clock harness). */
    void shiftPastKickOff(String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "the first post-kickoff access finalizes: snapshot == the ballots, stable"() {
        given: "a confirmed match with a live vote history; kick-off passes"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId, pastCloseBody())
        def seeded = [
                registerMember("admin-1", teamId, "Player 1"),
                registerMember("admin-1", teamId, "Player 2"),
        ]
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(seeded[0]),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC))
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(seeded[1]),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-28T11:00:00Z"), ZoneOffset.UTC))
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        confirmByFillIn("admin-1", teamId, matchId, 3)
        shiftPastKickOff(matchId)

        when: "the member reads after kick-off"
        def match = matchDetail("member-1", teamId, matchId)
        then: "the match locked and the snapshot is EXACTLY the ballots, vote-time order"
        jdbc.queryForObject("SELECT locked_at FROM matches WHERE id = ?", OffsetDateTime.class,
                UUID.fromString(matchId)).toInstant() == Instant.parse("2026-09-01T10:00:00Z")
        !match.get("votingOpen").booleanValue()
        match.get("confirmed").booleanValue()
        match.get("confirmationSource").textValue() == "MANUAL"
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
        def matchId = createdMatchId("admin-1", teamId, pastCloseBody())
        registerMember("admin-1", teamId, "Player 1")
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        confirmByFillIn("admin-1", teamId, matchId, 1)
        shiftPastKickOff(matchId)

        expect: "the list is the FIRST post-kickoff access — it finalizes"
        def list = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        list.get(0).get("participants").size() == 1
        jdbc.queryForObject("SELECT locked_at IS NOT NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
    }

    def "the snapshot captures the vote history; mutations are kicked off"() {
        given: "a live vote history on a future match, confirmed by fill-in"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        addMember("admin-1", "member-2", teamId)
        def matchId = createdMatchId("admin-1", teamId, pastCloseBody())
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        optIn("member-2", teamId, matchId).andExpect(status().isCreated())
        confirmByFillIn("admin-1", teamId, matchId, 2)
        shiftPastKickOff(matchId)

        expect: "the snapshot carries both voters"
        def participants = matchDetail("member-1", teamId, matchId).get("participants")
        participants.size() == 2
        and: "ballot mutations at/after kick-off are MATCH_KICKED_OFF"
        optIn("member-1", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        mvc.perform(delete("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
    }

    def "the denormalized name survives later profile edits"() {
        given: "a finalized match with one seeded participant"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId, pastCloseBody())
        def profileId = registerMember("admin-1", teamId, "Player 1")
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(profileId),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-28T10:00:00Z"), ZoneOffset.UTC))
        confirmByFillIn("admin-1", teamId, matchId, 1)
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
