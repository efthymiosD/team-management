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

@AutoConfigureMockMvc
class MatchHistoryIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()


    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    void cleanup() {
        truncate("teams", "team_memberships", "team_invites", "player_profiles")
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

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    /** Time shift ONLY (never business state). */
    void shiftMatch(String matchId, String startsAt, String votingClosesAt) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse(startsAt), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse(votingClosesAt), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    /** A played-and-recorded match: 10 voters auto-confirmed at close, then the result.
     *  Optional named counts and guest slots per side (defaults: 5v5, no guests). */
    String playedMatch(String teamId, String admin, int scoreA, int scoreB, int namedA = 5,
            int namedB = 5, int guestsA = 0, int guestsB = 0) {
        def matchId = createdMatchId(admin, teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90,"label":"Sunday game"}')
        (1..10).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")
        closeJobs.runDue()
        shiftMatch(matchId, "2026-08-31T09:00:00Z", "2026-08-30T09:00:00Z")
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

    // --- scenarios ---------------------------------------------------------

    def "a member reads the team's match history: score, season and the exact squads"() {
        given: "a team with one played-and-recorded match"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = playedMatch(teamId, "admin-1", 3, 1)
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }
        def seasonId = jdbc.queryForObject("SELECT season_id FROM match_results WHERE match_id = ?",
                String.class, UUID.fromString(matchId))

        when: "a plain member (not the admin) reads the history"
        def body = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("member-4")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)

        then: "the single record carries the match metadata, the score and the season"
        body.size() == 1
        body[0].get("matchId").textValue() == matchId
        body[0].get("label").textValue() == "Sunday game"
        body[0].get("startsAt").textValue() == "2026-08-31T09:00:00Z"
        body[0].get("scoreA").intValue() == 3
        body[0].get("scoreB").intValue() == 1
        body[0].get("seasonId").textValue() == seasonId
        body[0].get("seasonSequence").intValue() == 1
        and: "the guestless game renders zero guest slots on both sides"
        body[0].get("guestsA").longValue() == 0
        body[0].get("guestsB").longValue() == 0
        and: "the exact final squads — side entries carry only the snapshotted identity"
        body[0].get("sideA").collect { it.get("profileId").textValue() }.toSet() ==
                voters.take(5).toSet()
        body[0].get("sideB").collect { it.get("profileId").textValue() }.toSet() ==
                voters.drop(5).toSet()
        body[0].get("sideA")[0].size() == 2
        body[0].get("sideA")[0].get("fullName").textValue() != null
    }

    def "a member removed later stays visible in the historical squads"() {
        given: "a played match whose member is removed afterwards (all matches resolved)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = playedMatch(teamId, "admin-1", 2, 2)
        def removed = myProfileIdOf("member-7", teamId)
        def removedName = jdbc.queryForObject(
                "SELECT full_name FROM result_sides rs JOIN match_results mr ON mr.id = rs.result_id "
                        + "WHERE mr.match_id = ? AND rs.profile_id = ?",
                String.class, UUID.fromString(matchId), UUID.fromString(removed))
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removed)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())

        when:
        def body = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)

        then: "the removed member's snapshotted name stays in the historical squad"
        def sides = (body[0].get("sideA") + body[0].get("sideB")).toList()
        sides.collect { it.get("profileId").textValue() }.contains(removed)
        sides.find { it.get("profileId").textValue() == removed }
                .get("fullName").textValue() == removedName
    }

    def "a non-member cannot read the history and an empty history is an empty list"() {
        given: "a team with no recorded results and an outside account"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }

        expect: "an empty history for a member"
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString).isEmpty()
        and: "a non-member is rejected"
        mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("outsider")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
    }

    // --- FEAT-003: imported results join the history (BV-017/BV-018) --------

    Map importMatch(String admin, String teamId, Map payload, int status = 200) {
        def response = mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content(json.writeValueAsBytes(payload)))
                .andReturn().response
        assert response.status == status
        response.contentAsByteArray.length == 0 ? [:] : json.readValue(response.contentAsByteArray, Map)
    }

    List<String> importMembers(String admin, String teamId, List<String> names) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: names.collect { [fullName: it, phone: "+3069455500" + phoneSeq.incrementAndGet()] }])))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString).get("imported")
                .toList().collect { it.get("profileId").textValue() }
    }

    def "imported results join the history sorted by kick-off with their label and season (BV-017)"() {
        given: "a played-and-recorded app match and an EARLIER imported game"
        def teamId = teamIdOf("admin-1", "FC History")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        importMembers("admin-1", teamId, ["Import Nick", "Import Aris"])
        def matchId = playedMatch(teamId, "admin-1", 3, 1)   // app row: played 2026-08-31T09:00Z
        importMatch("admin-1", teamId, [games: [
                [label: "Matchday 1", kickOff: "2026-02-20T18:00:00+01:00", scoreA: 2, scoreB: 0,
                 sideA: ["Import Nick"], sideB: ["Import Aris"], guestsA: 0, guestsB: 0]]])

        when: "a member reads the history"
        def body = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("member-2")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)

        then: "both rows are listed, newest kick-off first"
        body.size() == 2
        and: "the app row keeps its match navigation"
        def appRow = body[0]
        appRow.get("matchId").textValue() == matchId
        appRow.get("imported").booleanValue() == false
        appRow.get("label").textValue() == "Sunday game"
        and: "the imported row carries NO match id, its persisted label and the played time"
        def importedRow = body[1]
        importedRow.get("matchId").isNull()
        importedRow.get("imported").booleanValue() == true
        importedRow.get("label").textValue() == "Matchday 1"
        importedRow.get("startsAt").textValue() == "2026-02-20T17:00:00Z"
        importedRow.get("seasonSequence").intValue() == 1
        importedRow.get("sideA")[0].get("fullName").textValue() == "Import Nick"
        importedRow.get("sideA")[0].size() == 2
    }

    def "an unlabeled imported row renders through the payload's null label (BV-017)"() {
        given: "an imported game without a label"
        def teamId = teamIdOf("admin-1", "FC Labels")
        importMembers("admin-1", teamId, ["Import Nick", "Import Aris"])
        importMatch("admin-1", teamId, [games: [
                [kickOff: "2026-02-21T18:00:00+01:00", scoreA: 1, scoreB: 1,
                 sideA: ["Import Nick"], sideB: ["Import Aris"], guestsA: 0, guestsB: 0]]])

        expect: "the history read carries the null label (the view applies its fallback)"
        def row = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)[0]
        row.get("label").isNull()
        row.get("imported").booleanValue() == true
    }

    // --- per-side guest slots in the history payload -------------------------

    def "the history payload carries the stored per-side guest counts for app and imported rows"() {
        given: "a guestful app game plus an UNEVEN imported game and a guestless one"
        def teamId = teamIdOf("admin-1", "FC Guests")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        importMembers("admin-1", teamId, ["Import Nick", "Import Aris", "Import Vasilis"])
        // Recorded 2 guests on A and 1 on B over equal 5v5 named squads —
        // the STORED slots are post-balancing (the shorter side is padded).
        playedMatch(teamId, "admin-1", 2, 1, 5, 5, 2, 1)
        importMatch("admin-1", teamId, [games: [
                [label: "Uneven day", kickOff: "2026-02-20T18:00:00+01:00", scoreA: 2, scoreB: 0,
                 sideA: ["Import Nick"], sideB: ["Import Aris", "Import Vasilis"],
                 guestsA: 0, guestsB: 0],
                [label: "Even day", kickOff: "2026-02-21T18:00:00+01:00", scoreA: 1, scoreB: 1,
                 sideA: ["Import Nick"], sideB: ["Import Aris"], guestsA: 0, guestsB: 0]]])

        when: "a member reads the history"
        def body = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("member-2")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)

        then: "the app row carries the STORED guest slots — 2 on A, the B side padded to 2"
        def appRow = body.find { it.get("label").textValue() == "Sunday game" }
        appRow.get("guestsA").longValue() == 2
        appRow.get("guestsB").longValue() == 2
        and: "the uneven imported row carries the padded guest on side A only (totals 2:2)"
        def uneven = body.find { it.get("label").textValue() == "Uneven day" }
        uneven.get("guestsA").longValue() == 1
        uneven.get("guestsB").longValue() == 0
        and: "the guestless imported row renders zero on both sides"
        def even = body.find { it.get("label").textValue() == "Even day" }
        even.get("guestsA").longValue() == 0
        even.get("guestsB").longValue() == 0
    }
}
