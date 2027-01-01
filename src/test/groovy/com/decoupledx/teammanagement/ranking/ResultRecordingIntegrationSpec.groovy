package com.decoupledx.teammanagement.ranking

import com.decoupledx.common.event.DomainEventPublisher
import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.ResultDeleted
import com.decoupledx.teammanagement.match.adapter.api.ResultEdited
import com.decoupledx.teammanagement.match.adapter.api.ResultRecorded
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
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
 * Black-box result recording over real PostgreSQL: the admin gate, the
 * kicked-off gate, the snapshot side validation, the bean-validated scores,
 * the lazy Season 1 stamping and the immediate stats derivation.
 */
@AutoConfigureMockMvc
class ResultRecordingIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger registerSeq = new java.util.concurrent.atomic.AtomicInteger()


    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    PlayerProfileApi players

    @Autowired
    DomainEventPublisher events

    @Autowired
    TransactionRunner tx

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
                    .content('{"fullName":"Player ' + i + '","preferredPositions":["GK"],"phone":"+486000000' + registerSeq.incrementAndGet() + '"}'))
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

    /** Simulates the clock advancing past kick-off, then freezes the roster. */
    void kickOff(String matchId) {
jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ?, "
                + "status = 'CONFIRMED', ballot_state = 'CLOSED', confirmed_at = ?, "
                + "confirmation_source = 'AUTO', confirmed_size = 10 WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-29T18:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        mvc.perform(get("/api/teams/{teamId}/matches/{matchId}",
                jdbc.queryForObject("SELECT team_id::text FROM matches WHERE id = ?", String,
                        UUID.fromString(matchId)),
                matchId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
    }

    def record(String account, String teamId, String matchId, String body) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(body))
    }

    List<Map<String, Object>> seasonStats(String teamId) {
        jdbc.queryForList("SELECT profile_id::text AS pid, games, wins, draws, losses, points, "
                + "registration_order FROM player_stats WHERE team_id = ? "
                + "ORDER BY registration_order", UUID.fromString(teamId))
    }

    int rows(String table, String where, Object... params) {
        jdbc.queryForObject("SELECT count(*) FROM " + table + where, Integer.class, params)
    }

    // --- scenarios ---------------------------------------------------------

    def "a team admin records the final score post-kick-off; stats derive via the reaction (BV-001)"() {
        given: "a kicked-off size-10 match whose snapshot holds ten opted-in players"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 10)
        kickOff(matchId)
        def sideA = optIns[0..4]
        def sideB = optIns[5..9]
        when:
        def recorded = record("admin-1", teamId, matchId,
                '{"scoreA":3,"scoreB":1,"sideA":' + sideA.collect { '"' + it + '"' } + ","
                        + '"sideB":' + sideB.collect { '"' + it + '"' } + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath('$.matchId').value(matchId))
                .andExpect(jsonPath('$.scoreA').value(3))
                .andExpect(jsonPath('$.scoreB').value(1))
                .andExpect(jsonPath('$.version').value(0))
                .andExpect(jsonPath('$.sideA.length()').value(5))
                .andExpect(jsonPath('$.sideB.length()').value(5))
                .andReturn().response.contentAsString
        def recordedTree = json.readTree(recorded)
        def seasonId = recordedTree.get("seasonId").textValue()
        then: "both sides echo their snapshotted participants"
        recordedTree.get("sideA").collect { it.get("profileId").textValue() } as Set == sideA as Set
        recordedTree.get("sideB").collect { it.get("profileId").textValue() } as Set == sideB as Set
        recordedTree.get("sideA").collect { it.get("fullName").textValue() } as Set
                == ["Player 1", "Player 2", "Player 3", "Player 4", "Player 5"] as Set
        and: "the result echoes on the member read"
        def echo = json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/"
                + matchId + "/result")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.scoreA').value(3))
                .andReturn().response.contentAsString)
        echo.get("sideB").collect { it.get("fullName").textValue() } as Set
                == ["Player 6", "Player 7", "Player 8", "Player 9", "Player 10"] as Set
        echo.get("sideB").collect { it.get("profileId").textValue() } as Set == sideB as Set
        then: "the write was stamped with the lazily created Season 1 (open, sequence 1)"
        rows("seasons", " WHERE team_id = ? AND id = ? AND sequence = 1 AND ended_at IS NULL",
                UUID.fromString(teamId), UUID.fromString(seasonId)) == 1
        and: "the persisted result carries app-match provenance, not import metadata"
        jdbc.queryForObject("""
                SELECT count(*) FROM match_results r JOIN matches m ON m.id = r.match_id
                WHERE m.id = ? AND r.played_at = m.starts_at AND r.played_zone = 'UTC'
                    AND r.played_time_policy = 'APP_MATCH_START_INSTANT' AND r.rating_format = 'APP_MATCH'
                    AND r.rating_eligible AND r.dataset_id IS NULL AND r.source_row IS NULL
                    AND r.played_source_local IS NULL AND r.created_by = r.updated_by
                    AND r.created_at = r.updated_at AND r.version = 0
                """, Integer, UUID.fromString(matchId)) == 1
        and: "the stats derive from the recorded event (async reaction window): side A won, side B lost"
        def statsDerived = awaitReaction(5000) {
            def stats = seasonStats(teamId)
            if (stats.size() != 10) {
                return false
            }
            (0..4).each { i ->
                assert stats[i].games == 1 && stats[i].wins == 1 && stats[i].draws == 0
                assert stats[i].losses == 0 && stats[i].points == 3
            }
            (5..9).each { i ->
                assert stats[i].games == 1 && stats[i].wins == 0 && stats[i].draws == 0
                assert stats[i].losses == 1 && stats[i].points == 0
            }
            stats*.registration_order == [1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L]
        }
        statsDerived
        and: "career materializes in the same refresh"
        rows("career_stats", " WHERE team_id = ?", UUID.fromString(teamId)) == 10
    }

    def "BV-049: career is rebuilt across seasons after record, edit, delete and stale event replay"() {
        given:
        def team = teamIdOf("admin-1", "Career team")
        def otherTeam = teamIdOf("admin-1", "Other team")
        def firstMatch = createdMatchId("admin-1", team)
        def roster = seedOptIns("admin-1", team, firstMatch, 2)
        def otherMatch = createdMatchId("admin-1", otherTeam)
        def otherRoster = seedOptIns("admin-1", otherTeam, otherMatch, 2)
        kickOff(firstMatch)
        kickOff(otherMatch)
        recordScore("admin-1", otherTeam, otherMatch, otherRoster, 0, 0)
        assert awaitReaction(5000) { counters(otherTeam, otherRoster) == [[1, 0, 1, 0, 1], [1, 0, 1, 0, 1]] }
        def otherBefore = career(otherTeam, otherRoster)

        when:
        def first = recordScore("admin-1", team, firstMatch, roster, 2, 0)
        then:
        awaitReaction(5000) { counters(team, roster) == [[1, 1, 0, 0, 3], [1, 0, 0, 1, 0]] }
        career(team, otherRoster).isEmpty()

        when:
        mvc.perform(post("/api/teams/{teamId}/seasons/end", team).with(JwtSupport.account("admin-1")))
                .andExpect(status().is2xxSuccessful())
        def secondMatch = createdMatchId("admin-1", team)
        jdbc.update("""
                INSERT INTO match_ballots (match_id, profile_id, voted_at)
                SELECT ?, profile_id, voted_at FROM match_ballots WHERE match_id = ?
                """, UUID.fromString(secondMatch), UUID.fromString(firstMatch))
        kickOff(secondMatch)
        def second = recordScore("admin-1", team, secondMatch, roster, 1, 1)
        UUID actor = jdbc.queryForObject("SELECT created_by FROM match_results WHERE id = ?",
                UUID, UUID.fromString(second.resultId))
        then: "the same players contribute in both seasons"
        second.seasonId != first.seasonId
        awaitReaction(5000) { counters(team, roster) == [[2, 1, 1, 0, 4], [2, 0, 1, 1, 1]] }

        when:
        def route = "/api/teams/$team/matches/$secondMatch/result"
        mvc.perform(put(route).with(JwtSupport.account("admin-1")).contentType("application/json")
                .content('{"scoreA":0,"scoreB":1,"version":0}'))
                .andExpect(status().isOk())
        then:
        awaitReaction(5000) { counters(team, roster) == [[2, 1, 0, 1, 3], [2, 1, 0, 1, 3]] }

        when:
        mvc.perform(delete(route).with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())
        then:
        awaitReaction(5000) { counters(team, roster) == [[1, 1, 0, 0, 3], [1, 0, 0, 1, 0]] }

        when: "record and edit are redelivered after the delete, followed by a duplicate delete"
        def beforeReplay = career(team, roster)
        def args = [second.resultId, team, second.seasonId, secondMatch].collect { UUID.fromString(it) }
        Instant at = Instant.parse("2026-09-01T10:00:00Z")
        [new ResultRecorded(*args, null, null, actor, at),
         new ResultEdited(*args, null, null, actor, at),
         new ResultDeleted(*args, null, null, actor, at)].each { event ->
            tx.run {
                events.publish(event)
                null
            }
            assert awaitReaction(5000) {
                rows("event_publication", " WHERE serialized_event LIKE ?", "%${second.resultId}%".toString()) == 0
            }
            assert career(team, roster) == beforeReplay
        }
        mvc.perform(delete("/api/teams/{teamId}/matches/{matchId}/result", team, firstMatch)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())
        then: "the last result's deletion prunes all career rows for this team only"
        awaitReaction(5000) { career(team, roster).isEmpty() }
        career(otherTeam, otherRoster) == otherBefore
    }

    private Map recordScore(String admin, String team, String match, List<String> roster,
                            int scoreA, int scoreB) {
        String body = json.writeValueAsString([scoreA: scoreA, scoreB: scoreB,
                sideA: [roster[0]], sideB: [roster[1]]])
        json.readValue(record(admin, team, match, body)
                .andExpect(status().isCreated()).andReturn().response.contentAsString, Map)
    }

    private List career(String team, List<String> roster) {
        players.careerStats(UUID.fromString(team), roster.collect { UUID.fromString(it) })
                .sort(false) { roster.indexOf(it.profileId().toString()) }
    }

    private List<List<Integer>> counters(String team, List<String> roster) {
        career(team, roster).collect { [it.games(), it.wins(), it.draws(), it.losses(), it.points()] }
    }

    def "unauthorized result entry is rejected: member 403 NOT_TEAM_ADMIN, non-member 403 NOT_TEAM_MEMBER (BV-002)"() {
        given: "a kicked-off match and a claimed member of the team"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        def body = '{"scoreA":3,"scoreB":1,"sideA":["' + optIns[0] + '"],"sideB":["' + optIns[1] + '"]}'
        when:
        record("member-1", teamId, matchId, body)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        then:
        record("outsider-1", teamId, matchId, body)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "no result row and no lazily created season survives the rejections"
        rows("match_results", "") == 0
        rows("seasons", "") == 0
    }

    def "a result cannot be recorded before kick-off (BV-003)"() {
        given: "a future match with opt-ins but no frozen snapshot yet"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        when:
        record("admin-1", teamId, matchId,
                '{"scoreA":3,"scoreB":1,"sideA":["' + optIns[0] + '"],"sideB":["' + optIns[1] + '"]}')
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_KICKED_OFF"))
        then:
        rows("match_results", "") == 0
        rows("seasons", "") == 0
    }

    def "a duplicate participant across the two sides is rejected (BV-004)"() {
        given: "a kicked-off match with two snapshot players"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        when:
        record("admin-1", teamId, matchId,
                '{"scoreA":2,"scoreB":2,"sideA":["' + optIns[0] + '","' + optIns[1]
                        + '"],"sideB":["' + optIns[1] + '"]}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("RESULT_PARTICIPANT_DUPLICATED"))
        then:
        rows("match_results", "") == 0
    }

    def "a foreign player and an empty side are rejected"() {
        given: "a kicked-off match with two snapshot players and a pending member of another team"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def otherTeam = teamIdOf("admin-2", "Other team")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        def outsider = mvc.perform(post("/api/teams/" + otherTeam + "/members")
                .with(JwtSupport.account("admin-2"))
                .contentType("application/json")
                .content('{"fullName":"Player 9","preferredPositions":["GK"],"phone":"+48600000000"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        def foreignPlayer = json.readTree(outsider).get("profileId").textValue()
        kickOff(matchId)
        when: "a side containing a foreign profile"
        record("admin-1", teamId, matchId,
                '{"scoreA":3,"scoreB":1,"sideA":["' + optIns[0] + '","' + foreignPlayer
                        + '"],"sideB":["' + optIns[1] + '"]}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("RESULT_SIDES_INVALID"))
        and: "an empty side"
        record("admin-1", teamId, matchId,
                '{"scoreA":3,"scoreB":1,"sideA":[],"sideB":["' + optIns[1] + '"]}')
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("RESULT_SIDES_INVALID"))
        then:
        rows("match_results", "") == 0
    }

    def "scores must be nonnegative integers; bean validation fails the rest (BV-006)"() {
        given: "a kicked-off match with two snapshot players"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        def optIns = seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        def sides = '"sideA":["' + optIns[0] + '"],"sideB":["' + optIns[1] + '"]'
        when: "a negative score"
        record("admin-1", teamId, matchId, '{"scoreA":-1,"scoreB":0,' + sides + '}')
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
        and: "a non-integer score"
        record("admin-1", teamId, matchId, '{"scoreA":1.5,"scoreB":0,' + sides + '}')
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
        then: "no result row exists for either rejected payload"
        rows("match_results", "") == 0
    }

    def "the result read is honest about an unrecorded match"() {
        given: "a kicked-off match without a recorded result"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def matchId = createdMatchId("admin-1", teamId)
        seedOptIns("admin-1", teamId, matchId, 2)
        kickOff(matchId)
        expect:
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("RESULT_NOT_FOUND"))
    }
}
