package com.decoupledx.teammanagement.ranking

import com.decoupledx.teammanagement.ranking.domain.RankingRules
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box recalculation over real PostgreSQL: the synchronous rebuild of
 * the season stats and the career accumulator on every result edit/delete,
 * the registration-order tie-break stability and the career-based tier.
 */
@AutoConfigureMockMvc
class StatsRecalculationIntegrationSpec extends PostgresIntegrationSpec {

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

    String register(String adminAccount, String teamId, String fullName) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+48 600 000 000"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("profileId").textValue()
    }

    void addBallot(String matchId, String profileId, String votedAt) {
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(profileId),
                OffsetDateTime.ofInstant(Instant.parse(votedAt), ZoneOffset.UTC))
    }

    String createdMatchId(String adminAccount, String teamId) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:30:00Z","requiredTeamSize":10}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    void kickOff(String teamId, String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
    }

    /** A kicked-off match with the given profiles as the frozen roster. */
    List<String> kickedOffMatch(String adminAccount, String teamId, List<String> optIns) {
        def matchId = createdMatchId(adminAccount, teamId)
        optIns.eachWithIndex { profileId, i ->
            addBallot(matchId, profileId, "2026-08-28T1" + i + ":00:00Z")
        }
        kickOff(teamId, matchId)
        [matchId] + optIns
    }

    def record(String account, String teamId, String matchId, String body) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(body))
    }

    /** Records a result where the first player's side beats the second's 3:1. */
    void recordWin(String adminAccount, String teamId, List<String> match) {
        record(adminAccount, teamId, match[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                .andExpect(status().isCreated())
    }

    List<Map<String, Object>> seasonStats(String teamId) {
        jdbc.queryForList("SELECT profile_id::text AS pid, games, wins, draws, losses, points, "
                + "registration_order FROM player_stats WHERE team_id = ? "
                + "ORDER BY registration_order", UUID.fromString(teamId))
    }

    Map<String, Map<String, Object>> careerRows(String teamId) {
        jdbc.queryForList("SELECT profile_id::text AS pid, games, wins, draws, losses, points "
                + "FROM career_stats WHERE team_id = ?", UUID.fromString(teamId))
                .collectEntries { [it.pid, it] }
    }

    List<String> ranksOf(String teamId) {
        def rows = seasonStats(teamId)
        rows.collect { row ->
            [pid: row.pid,
             points: row.points,
             permille: RankingRules.roundedWinRatePermille(row.wins as int, row.games as int),
             order: row.registration_order]
        }.toSorted { a, b ->
            RankingRules.compareSeasonRows(a.points as int, a.permille as int, a.order as int,
                    b.points as int, b.permille as int, b.order as int)
        }*.pid
    }

    int rows(String table, String where, Object... params) {
        jdbc.queryForObject("SELECT count(*) FROM " + table + where, Integer.class, params)
    }

    // --- scenarios ---------------------------------------------------------

    def "an outcome-flipping edit reorders ranks; a delete restores the prior state; career counters survive both (BV-008)"() {
        given: "a kicked-off match recorded 3:1 — Player 1's side won"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def p1 = register("admin-1", teamId, "Player 1")
        def p2 = register("admin-1", teamId, "Player 2")
        def match = kickedOffMatch("admin-1", teamId, [p1, p2])
        recordWin("admin-1", teamId, match)
        when: "the edit flips the outcome to 1:3"
        mvc.perform(put("/api/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":1,"scoreB":3,"version":0}'))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.scoreA').value(1))
                .andExpect(jsonPath('$.scoreB').value(3))
                .andExpect(jsonPath('$.version').value(1))
        then: "the season stats reflect the flip and the rank order follows"
        def flipped = seasonStats(teamId).collectEntries { [it.pid, it] }
        flipped[p1].games == 1 && flipped[p1].losses == 1
        flipped[p1].wins == 0 && flipped[p1].points == 0
        flipped[p2].games == 1 && flipped[p2].wins == 1
        flipped[p2].points == 3
        ranksOf(teamId) == [p2, p1]
        and: "the career counters were RECOMPUTED (same-source), not drifted"
        def careers = careerRows(teamId)
        careers[p1].games == 1 && careers[p1].points == 0
        careers[p2].games == 1 && careers[p2].points == 3
        when: "the result is deleted"
        mvc.perform(delete("/api/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())
        then: "the projections are exactly the pre-result state"
        rows("match_results", "") == 0
        rows("result_sides", "") == 0
        rows("player_stats", " WHERE team_id = ?", UUID.fromString(teamId)) == 0
        rows("career_stats", " WHERE team_id = ?", UUID.fromString(teamId)) == 0
        and: "the read is honest afterwards"
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + match[0] + "/result")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("RESULT_NOT_FOUND"))
    }

    def "career counters accumulate across results and survive further edits (BV-008)"() {
        given: "two results for the SAME two players: a 3:1 win, then a 2:2 draw"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def p1 = register("admin-1", teamId, "Player 1")
        def p2 = register("admin-1", teamId, "Player 2")
        def first = kickedOffMatch("admin-1", teamId, [p1, p2])
        recordWin("admin-1", teamId, first)
        def second = kickedOffMatch("admin-1", teamId, [p1, p2])
        record("admin-1", teamId, second[0],
                '{"scoreA":2,"scoreB":2,"sideA":["' + p2 + '"],"sideB":["' + p1 + '"]}')
                .andExpect(status().isCreated())
        when:
        def careers = careerRows(teamId)
        then: "Player 1: win + draw = 4 points; Player 2: loss + draw = 1 point"
        careers[p1].games == 2 && careers[p1].wins == 1 && careers[p1].draws == 1
        careers[p1].points == 4
        careers[p2].games == 2 && careers[p2].losses == 1 && careers[p2].draws == 1
        careers[p2].points == 1
        when: "the second result's edit turns the draw into a loss for Player 1"
        mvc.perform(put("/api/teams/" + teamId + "/matches/" + second[0] + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":2,"scoreB":0,"version":0}'))
                .andExpect(status().isOk())
        then: "the career totals recompute over ALL seasons' rows, not incrementally"
        def careers2 = careerRows(teamId)
        careers2[p1].games == 2 && careers2[p1].wins == 1 && careers2[p1].losses == 1
        careers2[p1].points == 3
        careers2[p2].games == 2 && careers2[p2].wins == 1 && careers2[p2].draws == 0
        careers2[p2].points == 3
    }

    def "the registration-order tie-break ranks the earlier-registered player and never changes (BV-009)"() {
        given: "two players trading 3:1 wins over two results — equal points, equal win rate"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def p1 = register("admin-1", teamId, "Player 1")
        def p2 = register("admin-1", teamId, "Player 2")
        def first = kickedOffMatch("admin-1", teamId, [p1, p2])
        recordWin("admin-1", teamId, first)
        def second = kickedOffMatch("admin-1", teamId, [p1, p2])
        record("admin-1", teamId, second[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + p2 + '"],"sideB":["' + p1 + '"]}')
                .andExpect(status().isCreated())
        def stats = seasonStats(teamId).collectEntries { [it.pid, it] }
        when:
        def ranks = ranksOf(teamId)
        then: "both sit on 3 points at 500 permille; the LOWER registration order ranks first"
        stats[p1].points == 3 && stats[p2].points == 3
        stats[p1].registration_order < stats[p2].registration_order
        ranks == [p1, p2]
        when: "a third result brings a NEW player into the season"
        def p3 = register("admin-1", teamId, "Player 3")
        def p4 = register("admin-1", teamId, "Player 4")
        def third = kickedOffMatch("admin-1", teamId, [p3, p4])
        record("admin-1", teamId, third[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + p3 + '"],"sideB":["' + p4 + '"]}')
                .andExpect(status().isCreated())
        then: "the earlier players' registration orders NEVER change on the later recalc"
        def statsAfter = seasonStats(teamId).collectEntries { [it.pid, it] }
        statsAfter[p1].registration_order == stats[p1].registration_order
        statsAfter[p2].registration_order == stats[p2].registration_order
        statsAfter[p3].registration_order > stats[p2].registration_order
        and: "the tie-break order between the two equals stays the earlier first"
        def ranksAfter = ranksOf(teamId)
        ranksAfter.indexOf(p1) < ranksAfter.indexOf(p2)
    }

    def "the tier follows CAREER points; a zero-point player with career games keeps it (BV-011)"() {
        given: "four straight 3:1 results — Player 1 always wins, Player 2 always loses"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def p1 = register("admin-1", teamId, "Player 1")
        def p2 = register("admin-1", teamId, "Player 2")
        def matches = (1..4).collect { kickedOffMatch("admin-1", teamId, [p1, p2]) }
        (0..2).each { i -> recordWin("admin-1", teamId, matches[i]) }
        def careers3 = careerRows(teamId)
        expect: "9 career points = the last BRONZE boundary"
        careers3[p1].points == 9
        RankingRules.tierFor(careers3[p1].points as int, careers3[p1].games as int) == "BRONZE"
        and: "Player 2 has career games but ZERO career points — tier BRONZE, never null"
        careers3[p2].games == 3 && careers3[p2].points == 0
        RankingRules.tierFor(careers3[p2].points as int, careers3[p2].games as int) == "BRONZE"
        when: "the fourth win crosses the SILVER boundary on career points"
        recordWin("admin-1", teamId, matches[3])
        def careers4 = careerRows(teamId)
        then:
        careers4[p1].points == 12
        RankingRules.tierFor(careers4[p1].points as int, careers4[p1].games as int) == "SILVER"
        and: "a member who never played has NO career row — the null tier case"
        def neverPlayed = register("admin-1", teamId, "Player 9")
        careerRows(teamId).containsKey(neverPlayed) == false
        RankingRules.tierFor(0, 0) == null
    }

    def "the win-rate permille mirrors the sort key, not a raw fraction (BV-012)"() {
        given: "two wins and a loss for Player 1 across three results"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def p1 = register("admin-1", teamId, "Player 1")
        def p2 = register("admin-1", teamId, "Player 2")
        def first = kickedOffMatch("admin-1", teamId, [p1, p2])
        recordWin("admin-1", teamId, first)
        def second = kickedOffMatch("admin-1", teamId, [p1, p2])
        record("admin-1", teamId, second[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + p2 + '"],"sideB":["' + p1 + '"]}')
                .andExpect(status().isCreated())
        def third = kickedOffMatch("admin-1", teamId, [p1, p2])
        recordWin("admin-1", teamId, third)
        when:
        def stats = seasonStats(teamId).collectEntries { [it.pid, it] }
        then: "2 wins in 3 games is stored as the counters the permille derives from"
        stats[p1].games == 3 && stats[p1].wins == 2
        and: "the display value divides the ROUNDED permille by ten — 66.7, not 66.66..."
        RankingRules.roundedWinRatePermille(2, 3) == 667
        667 / 10 == 66.7
        and: "Player 2 sits at the same denominator with their one win — 333 permille"
        stats[p2].games == 3 && stats[p2].wins == 1
        RankingRules.roundedWinRatePermille(1, 3) == 333
    }
}
