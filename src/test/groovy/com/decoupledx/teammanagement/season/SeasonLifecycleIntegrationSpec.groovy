package com.decoupledx.teammanagement.season

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box season lifecycle over real PostgreSQL: the lazy Season 1 on the
 * first result write, the admin end (close + auto-open the next in one
 * transaction), the honest double-end conflict, per-team isolation and the
 * result stamping around the boundary (a result written after the end
 * carries the NEW season).
 */
@AutoConfigureMockMvc
class SeasonLifecycleIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger registerSeq = new java.util.concurrent.atomic.AtomicInteger()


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

    /** A kicked-off match with the two named players as the frozen roster. */
    List<String> kickedOffMatch(String adminAccount, String teamId) {
        def matchId = createdMatchId(adminAccount, teamId)
        def optIns = seedOptIns(adminAccount, teamId, matchId, 2)
        kickOff(adminAccount, teamId, matchId)
        [matchId, optIns[0], optIns[1]]
    }

    def record(String account, String teamId, String matchId, String body) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(body))
    }

    def endSeason(String account, String teamId) {
        mvc.perform(post("/api/teams/" + teamId + "/seasons/end")
                .with(JwtSupport.account(account)))
    }

    def seasonList(String account, String teamId) {
        mvc.perform(get("/api/teams/" + teamId + "/seasons")
                .with(JwtSupport.account(account)))
    }

    List<Map<String, Object>> seasonRows(String teamId) {
        jdbc.queryForList("SELECT id::text AS sid, sequence, ended_at, "
                + "ended_by::text AS ended_by FROM seasons WHERE team_id = ? ORDER BY sequence",
                UUID.fromString(teamId))
    }

    // --- scenarios ---------------------------------------------------------

    def "no season exists until the first stats write; the lazy Season 1 opens on it (BV-047)"() {
        given: "a team that never recorded anything"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        expect: "the member season list is empty — no lazy open on reads"
        seasonList("admin-1", teamId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.length()').value(0))
        when: "the first result is recorded"
        def match = kickedOffMatch("admin-1", teamId)
        record("admin-1", teamId, match[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                .andExpect(status().isCreated())
        then: "Season 1 opened with the write and shows as the open season"
        def rows = seasonRows(teamId)
        rows.size() == 1
        rows[0].sequence == 1 && rows[0].ended_at == null
        seasonList("admin-1", teamId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.length()').value(1))
                .andExpect(jsonPath('$[0].sequence').value(1))
    }

    def "the admin end closes the open season and auto-opens the next in one shot (BV-047)"() {
        given: "a team with Season 1 open (created by a recorded result)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def match = kickedOffMatch("admin-1", teamId)
        record("admin-1", teamId, match[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                .andExpect(status().isCreated())
        when:
        def ended = endSeason("admin-1", teamId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.archivedSequence').value(1))
                .andExpect(jsonPath('$.newSequence').value(2))
                .andReturn().response.contentAsString
        then: "Season 1 is closed with the admin's stamp; Season 2 is open"
        def newSeasonId = json.readTree(ended).get("newSeasonId").textValue()
        def rows = seasonRows(teamId)
        rows.size() == 2
        rows[0].sequence == 1 && rows[0].ended_at != null
        rows[0].ended_by != null
        rows[1].sid == newSeasonId && rows[1].sequence == 2 && rows[1].ended_at == null
        and: "the member list shows both seasons"
        seasonList("admin-1", teamId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.length()').value(2))
    }

    def "the lifecycle continues: a sequential second end closes the auto-opened season (BV-047)"() {
        given: "a team whose Season 1 was ended (Season 2 auto-opened)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def match = kickedOffMatch("admin-1", teamId)
        record("admin-1", teamId, match[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                .andExpect(status().isCreated())
        endSeason("admin-1", teamId).andExpect(status().isOk())
        when:
        def secondEnd = endSeason("admin-1", teamId)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.archivedSequence').value(2))
                .andExpect(jsonPath('$.newSequence').value(3))
                .andReturn().response.contentAsString
        then: "Season 2 is closed; Season 3 is the open one"
        def newSeasonId = json.readTree(secondEnd).get("newSeasonId").textValue()
        def rows = seasonRows(teamId)
        rows.size() == 3
        rows[2].sid == newSeasonId && rows[2].ended_at == null
        rows[1].ended_at != null
        rows.findAll { it.ended_at == null }.size() == 1
    }

    def "test_BV-041 and BV-047 concurrent end closes once, rejects the other, and writes one archive"() {
        given: "a team with exactly ONE open season (Season 1)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def match = kickedOffMatch("admin-1", teamId)
        record("admin-1", teamId, match[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                .andExpect(status().isCreated())
        and:
        ExecutorService pool = Executors.newFixedThreadPool(2)
        def end = {
            endSeason("admin-1", teamId).andReturn().response
        } as Callable<MockHttpServletResponse>
        when:
        List<Future<MockHttpServletResponse>> attempts = jdbc.dataSource.connection.withCloseable { connection ->
            connection.autoCommit = false
            try {
                connection.prepareStatement(
                        "SELECT id FROM seasons WHERE team_id = ? AND ended_at IS NULL FOR UPDATE"
                ).withCloseable { statement ->
                    statement.setObject(1, UUID.fromString(teamId))
                    statement.executeQuery().withCloseable { resultSet -> assert resultSet.next() }
                }
                def requests = [pool.submit(end), pool.submit(end)]
                // Both statements must see the same open season before either can end it.
                assert awaitReaction(10_000) { blockedSeasonLocks() == 2 }
                requests
            } finally {
                connection.rollback()
            }
        }
        def responses = attempts.collect { it.get(10, TimeUnit.SECONDS) }
        def statuses = responses*.status
        then: "exactly one end lands; the loser is the honest already-ended conflict"
        statuses.count(200) == 1
        statuses.count(409) == 1
        json.readTree(responses.find { it.status == 409 }.contentAsString).get("title").textValue() ==
                "SEASON_ALREADY_ENDED"
        and: "the state is consistent — two seasons, one open"
        def rows = seasonRows(teamId)
        rows.size() == 2
        rows.findAll { it.ended_at != null }.size() == 1
        and: "the winning close alone snapshots the ranking, without duplicate rows"
        def archived = json.readTree(responses.find { it.status == 200 }.contentAsString)
                .get("archivedSeasonId").textValue()
        awaitReaction(5000) {
            def preview = mvc.perform(get("/api/teams/{teamId}/leaderboard", teamId)
                    .queryParam("seasonId", archived).with(JwtSupport.account("admin-1")))
                    .andExpect(status().isOk()).andReturn().response.contentAsString
            def board = json.readValue(preview, Map)
            !board.archivePending && board.top20*.profileId == match.tail() &&
                    board.top20*.rank == [1, 2] && board.top20*.points == [3, 0] && board.fullList.size() == 3
        }
        jdbc.queryForList("SELECT season_id FROM season_ranking_archives WHERE team_id = ?", UUID,
                UUID.fromString(teamId)) == [UUID.fromString(archived)]
        cleanup:
        pool?.shutdownNow()
    }

    def "ending a team that never opened a season is the same honest conflict (BV-047)"() {
        given: "a team with no results and therefore no seasons"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        expect:
        endSeason("admin-1", teamId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("SEASON_ALREADY_ENDED"))
        seasonRows(teamId).isEmpty()
    }

    def "only team admins end a season; outsiders are rejected (BV-047)"() {
        given: "a team with an open season and a plain member"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def match = kickedOffMatch("admin-1", teamId)
        record("admin-1", teamId, match[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + match[1] + '"],"sideB":["' + match[2] + '"]}')
                .andExpect(status().isCreated())
        expect: "the member gets the admin conflict"
        endSeason("member-1", teamId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        and: "the non-member gets the membership conflict"
        endSeason("outsider-1", teamId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "the season list is member-gated too"
        seasonList("outsider-1", teamId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "nothing was ended"
        seasonRows(teamId).findAll { it.ended_at != null }.isEmpty()
    }

    def "seasons are per-team isolated: ending one team leaves the other open (BV-047)"() {
        given: "two teams, each with an open Season 1"
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        def teamB = teamIdOf("admin-2", "Other Squad")
        def matchA = kickedOffMatch("admin-1", teamA)
        record("admin-1", teamA, matchA[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + matchA[1] + '"],"sideB":["' + matchA[2] + '"]}')
                .andExpect(status().isCreated())
        def matchB = kickedOffMatch("admin-2", teamB)
        record("admin-2", teamB, matchB[0],
                '{"scoreA":2,"scoreB":0,"sideA":["' + matchB[1] + '"],"sideB":["' + matchB[2] + '"]}')
                .andExpect(status().isCreated())
        when: "team A's admin ends THEIR season"
        endSeason("admin-1", teamA).andExpect(status().isOk())
        then: "team B's season is untouched"
        seasonRows(teamB).size() == 1
        seasonRows(teamB)[0].ended_at == null
        and: "the season reads never cross teams"
        seasonList("admin-2", teamB)
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.length()').value(1))
    }

    def "a result recorded AFTER the end carries the NEW season (BV-048)"() {
        given: "Season 1 opened by a recorded result"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        def first = kickedOffMatch("admin-1", teamId)
        record("admin-1", teamId, first[0],
                '{"scoreA":3,"scoreB":1,"sideA":["' + first[1] + '"],"sideB":["' + first[2] + '"]}')
                .andExpect(status().isCreated())
        def season1Id = jdbc.queryForObject(
                "SELECT id::text FROM seasons WHERE team_id = ? AND sequence = 1",
                String.class, UUID.fromString(teamId))
        when: "the admin ends Season 1 (Season 2 auto-opens)"
        endSeason("admin-1", teamId).andExpect(status().isOk())
        def season2Id = jdbc.queryForObject(
                "SELECT id::text FROM seasons WHERE team_id = ? AND sequence = 2",
                String.class, UUID.fromString(teamId))
        and: "a result is recorded after the boundary"
        def second = kickedOffMatch("admin-1", teamId)
        def recorded = record("admin-1", teamId, second[0],
                '{"scoreA":2,"scoreB":2,"sideA":["' + second[1] + '"],"sideB":["' + second[2] + '"]}')
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        then: "the stamp is the open season at the WRITE time — Season 2 (OQ-6)"
        json.readTree(recorded).get("seasonId").textValue() == season2Id
        season1Id != season2Id
        jdbc.queryForObject("SELECT season_id::text FROM match_results WHERE match_id = ?",
                String.class, UUID.fromString(second[0])) == season2Id
        and: "Season 1's stamp is untouched"
        jdbc.queryForObject("SELECT season_id::text FROM match_results WHERE match_id = ?",
                String.class, UUID.fromString(first[0])) == season1Id
    }

    def "test_BV-048 a write queued behind end reselects the successor season under lock"() {
        given:
        def team = teamIdOf("admin-1", "Queued write")
        def first = kickedOffMatch("admin-1", team)
        def second = kickedOffMatch("admin-1", team)
        def payload = { match -> json.writeValueAsString(
                [scoreA: 1, scoreB: 0, sideA: [match[1]], sideB: [match[2]]]) }
        def initial = json.readValue(record("admin-1", team, first[0], payload(first))
                .andExpect(status().isCreated()).andReturn().response.contentAsString, Map)
        ExecutorService pool = Executors.newFixedThreadPool(2)
        Future<MockHttpServletResponse> endRequest
        Future<MockHttpServletResponse> resultRequest

        when: "end and then result recording wait on the same season row"
        jdbc.dataSource.connection.withCloseable { connection ->
            connection.autoCommit = false
            try {
                connection.prepareStatement(
                        "SELECT id FROM seasons WHERE team_id = ? AND ended_at IS NULL FOR UPDATE"
                ).withCloseable { statement ->
                    statement.setObject(1, UUID.fromString(team))
                    statement.executeQuery().withCloseable { resultSet -> assert resultSet.next() }
                }
                endRequest = pool.submit({
                    endSeason("admin-1", team).andReturn().response
                } as Callable<MockHttpServletResponse>)
                assert awaitReaction(5000) { blockedSeasonLocks() == 1 }
                resultRequest = pool.submit({
                    record("admin-1", team, second[0], payload(second)).andReturn().response
                } as Callable<MockHttpServletResponse>)
                assert awaitReaction(5000) { blockedSeasonLocks() == 2 }
            } finally {
                connection.rollback()
            }
        }
        def ended = endRequest.get(10, TimeUnit.SECONDS)
        def recorded = resultRequest.get(10, TimeUnit.SECONDS)

        then:
        ended.status == 200
        recorded.status == 201
        def transition = json.readValue(ended.contentAsString, Map)
        transition.archivedSeasonId == initial.seasonId
        json.readValue(recorded.contentAsString, Map).seasonId == transition.newSeasonId
        jdbc.queryForList("""
                SELECT season_id::text FROM match_results WHERE team_id = ?
                """, String, UUID.fromString(team)).toSet() ==
                [initial.seasonId, transition.newSeasonId].toSet()

        cleanup:
        pool?.shutdownNow()
    }

    private int blockedSeasonLocks() {
        jdbc.queryForObject("""
                SELECT count(*) FROM pg_stat_activity
                WHERE datname = current_database()
                  AND wait_event_type = 'Lock'
                  AND query LIKE '%FROM seasons WHERE team_id = % AND ended_at IS NULL FOR UPDATE%'
                """, Integer)
    }
}
