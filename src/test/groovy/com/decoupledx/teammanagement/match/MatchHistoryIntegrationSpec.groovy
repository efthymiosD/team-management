package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class MatchHistoryIntegrationSpec extends MatchHistoryFixtures {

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
        def body = json.readTree(historyBody(teamId, "member-4"))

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
                .with(JwtSupport.admin("admin-1")))
                .andExpect(status().isNoContent())

        when:
        def body = json.readTree(historyBody(teamId, "admin-1"))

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
        json.readTree(historyBody(teamId, "member-1")).isEmpty()
        and: "a non-member is rejected"
        mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account("outsider")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
    }

    // --- FEAT-003: imported results join the history (BV-017/BV-018) --------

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
        def body = json.readTree(historyBody(teamId, "member-2"))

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
        def row = json.readTree(historyBody(teamId, "admin-1"))[0]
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
        playedMatch(teamId, "admin-1", 2, 1, 2, 1)
        importMatch("admin-1", teamId, [games: [
                [label: "Uneven day", kickOff: "2026-02-20T18:00:00+01:00", scoreA: 2, scoreB: 0,
                 sideA: ["Import Nick"], sideB: ["Import Aris", "Import Vasilis"],
                 guestsA: 0, guestsB: 0],
                [label: "Even day", kickOff: "2026-02-21T18:00:00+01:00", scoreA: 1, scoreB: 1,
                 sideA: ["Import Nick"], sideB: ["Import Aris"], guestsA: 0, guestsB: 0]]])

        when: "a member reads the history"
        def body = json.readTree(historyBody(teamId, "member-2"))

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
