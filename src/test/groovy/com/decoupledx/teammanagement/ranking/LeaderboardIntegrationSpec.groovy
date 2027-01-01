package com.decoupledx.teammanagement.ranking

import com.decoupledx.common.event.DomainEventPublisher
import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.ResultRecorded
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveService
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService
import com.decoupledx.teammanagement.season.adapter.api.SeasonEnded
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import tools.jackson.databind.ObjectMapper

import static org.mockito.ArgumentMatchers.any
import static org.mockito.ArgumentMatchers.eq
import static org.mockito.Mockito.doAnswer
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@AutoConfigureMockMvc
class LeaderboardIntegrationSpec extends PostgresIntegrationSpec {

    private final java.util.concurrent.atomic.AtomicInteger registerSeq = new java.util.concurrent.atomic.AtomicInteger()

    private static final String ADMIN = "standings-admin"
    private static final String MEMBER = "standings-member"
    private static final Instant NOW = Instant.parse("2026-09-01T10:00:00Z")

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired DomainEventPublisher events
    @Autowired TransactionRunner tx
    @Autowired RankingRatingsApi ratings

    @MockitoSpyBean StatsDerivationService projections
    @MockitoSpyBean SeasonArchiveService archives
    @MockitoSpyBean PlayerProfileApi players

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams")
    }

    def "test_BV-009 registration-order tie holds on later recalculations"() {
        given:
        def team = createTeam()
        def a = register(team, "Player Z")
        def b = register(team, "Player A")
        def opponent = register(team, "Opponent")
        def first = record(team, kickedOffMatch(team, [a, opponent]), [a], [opponent], 1, 0)
        assert awaitReaction(5000) { byId(board(team), a).points == 3 }
        def second = record(team, kickedOffMatch(team, [b, opponent]), [b], [opponent], 1, 0)
        def records = [first, second]

        when: "each player reaches 7 points and two wins in six matches"
        [a, b].each { player ->
            [[1, 0], [1, 1], [0, 1], [0, 1], [0, 1]].each { scores ->
                records << record(team, kickedOffMatch(team, [player, opponent]), [player], [opponent], *scores)
            }
        }

        then:
        awaitReaction(5000) {
            def rows = board(team).fullList.findAll { it.profileId in [a, b] }
            rows*.profileId == [a, b] &&
                    rows.collect { [it.games, it.wins, it.draws, it.losses, it.points, it.roundedWinRatePermille] } ==
                    [[6, 2, 1, 3, 7, 333], [6, 2, 1, 3, 7, 333]] &&
                    rows[0].rank + 1 == rows[1].rank
        }

        when: "redelivery recomputes the same source"
        def before = boardBytes(team)
        replay(team, records.first())
        then:
        boardBytes(team) == before
    }

    def "test_BV-010 comparator uses points, half-up permille, then lifetime order"() {
        given:
        def team = createTeam()
        def opponent = register(team, "Opponent")
        def control = record(team, kickedOffMatch(team, [team.actor, opponent]), [team.actor], [opponent], 1, 0)
        def specs = [
                ["Earlier lower permille", 1332, 3, 665],
                ["Earlier equal permille", 1333, 0, 667],
                ["Later equal permille", 1333, 0, 667],
                ["More points lower permille", 1332, 4, 664]
        ]
        def ids = specs.collect { register(team, it[0]) }
        specs.eachWithIndex { spec, i ->
            seedResults(team, control.seasonId, ids[i], spec[0], opponent, spec[1], spec[2], spec[3], i)
        }

        when:
        replay(team, control)

        then:
        def rows = board(team).fullList.findAll { it.profileId in ids }
        rows*.profileId == [ids[3], ids[1], ids[2], ids[0]]
        rows*.points == [4000, 3999, 3999, 3999]
        rows*.roundedWinRatePermille == [666, 667, 667, 666]
        rows*.rank == [2, 3, 4, 5]
    }

    def "test_BV-011 career tier boundaries survive a fresh season including null for never played"() {
        given:
        def team = createTeam()
        def opponent = register(team, "Opponent")
        def control = record(team, kickedOffMatch(team, [team.actor, opponent]), [team.actor], [opponent], 0, 1)
        def points = [9, 10, 19, 20, 29, 30, 39, 40]
        def tiers = ["BRONZE", "SILVER", "SILVER", "GOLD", "GOLD", "PLATINUM", "PLATINUM", "LEGEND"]
        def ids = points.collect { register(team, "Player $it") }
        def neverPlayed = register(team, "Never played")
        points.eachWithIndex { total, i ->
            seedResults(team, control.seasonId, ids[i], "Player $total", opponent,
                    total.intdiv(3), total % 3, 0, i)
        }
        replay(team, control)

        expect:
        def old = board(team)
        ids.collect { byId(old, it).careerPoints } == points
        ids.collect { byId(old, it).careerTier } == tiers
        byId(old, neverPlayed).careerTier == null
        with(byId(old, team.actor)) {
            games == 1
            careerPoints == 0
            careerTier == "BRONZE"
            rank != null
        }

        when:
        def ended = body(end(team))
        def current = board(team)

        then:
        current.seasonId == ended.newSeasonId
        current.top20 == []
        current.fullList.every { it.rank == null && it.games == 0 && it.points == 0 }
        ids.collect { byId(current, it).careerPoints } == points
        ids.collect { byId(current, it).careerTier } == tiers
        byId(current, neverPlayed).careerTier == null
        byId(current, team.actor).careerTier == "BRONZE"
    }

    def "test_BV-012 the exposed win percentage is exactly one decimal from the percent sort key"() {
        given:
        def team = createTeam()
        def a = register(team, "Player A")
        def b = register(team, "Player B")
        [[2, 1], [0, 1], [3, 1]].each { scores ->
            record(team, kickedOffMatch(team, [a, b]), [a], [b], *scores)
        }

        expect:
        awaitReaction(5000) {
            def current = board(team)
            current.top20*.profileId == [a, b] &&
                    current.top20*.roundedWinRatePermille == [667, 333] &&
                    current.top20*.winPercentage == [66.7, 33.3]
        }
    }

    def "test_BV-013 Top 20 excludes the remaining ranks and zero-game rows, and reads are teammates-only"() {
        given:
        def team = createTeam()
        def member = join(team)
        def opponent = register(team, "Opponent")
        def ids = (1..21).collect { register(team, "Player $it") }
        def control = record(team, kickedOffMatch(team, [team.actor, opponent]), [team.actor], [opponent], 0, 1)
        ids.eachWithIndex { id, i ->
            seedResults(team, control.seasonId, id, "Player ${i + 1}", opponent, 1, 0, 0, i)
        }
        replay(team, control)

        when:
        def current = json.readValue(boardBytes(team, null, MEMBER), Map)

        then:
        current.fullList.findAll { it.rank != null }*.rank == (1..23).toList()
        current.top20 == current.fullList.take(20)
        current.top20*.rank == (1..20).toList()
        current.fullList*.profileId.toSet() == (ids + [team.actor, opponent, member]).toSet()
        and: "FEAT-004 BV-130: the seeded fixtures bypass rating facts, so their display power is the DEFAULT 50; every row carries power"
        current.fullList.findAll { it.profileId in ids }*.power == [50] * ids.size()
        byId(current, member).power == 50
        byId(current, team.actor).power != null && byId(current, opponent).power != null
        with(byId(current, member)) {
            rank == null
            games == 0
            points == 0
            careerTier == null
        }
        read(team, null, "standings-outsider").andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        read(team, null, null).andExpect(status().isUnauthorized())
    }

    def "test_BV-130 every row carries display power and test_BV-144 the view batches ONE power read"() {
        given: "a team with several unrated members and fully settled reactions"
        def team = createTeam()
        def member = join(team)
        (1..5).each { register(team, "Power Player $it") }
        assert awaitReaction(10_000) {
            jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        }

        when: "the leaderboard is read with the power reads logged on the spy"
        def calls = []
        org.mockito.Mockito.doAnswer { invocation ->
            calls << "power"
            invocation.callRealMethod()
        }.when(players).powerProfiles(any())
        def board = board(team)

        then: "BV-130: all rows populated; an unrated player (no games) shows the default 50"
        board.fullList*.power.every { it == 50 }
        board.fullList.size() >= 6
        byId(board, member).power == 50
        and: "BV-144: ONE batched power read for the whole view, no alias fallback needed"
        calls == ["power"]
    }

    def "test_BV-040 close snapshots the whole board and test_BV-045 season continuity needs no power edit"() {        given:
        def team = createTeam()
        def member = join(team)
        def opponent = register(team, "Opponent")
        def beforeRead = board(team)
        assert beforeRead.seasonId == null && beforeRead.seasonSequence == 1
        assert byId(beforeRead, member).rank == null
        assert seasonList(team).isEmpty()
        assert jdbc.queryForObject("SELECT count(*) FROM player_ratings WHERE profile_id = ?", Integer, uuid(member)) == 0
        def first = record(team, kickedOffMatch(team, [member, opponent]), [member], [opponent], 1, 0)
        def ids = [uuid(member), uuid(opponent)]
        assert awaitReaction(5000) {
            byId(board(team), member).points == 3 &&
                    ratings.currentRatings(ids).ratings()*.ratedAppearances() == [1, 1]
        }
        def before = board(team)
        def ratingsBefore = ratings.currentRatings(ids)

        when:
        end(team, MEMBER).andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_ADMIN"))
        def ended = body(end(team))

        then:
        ended.archivedSeasonId == first.seasonId
        ended.newSequence == 2
        seasonList(team)*.seasonId == [first.seasonId, ended.newSeasonId]
        awaitReaction(5000) {
            def archived = board(team, first.seasonId)
            archived.archived && !archived.archivePending &&
                    archived.fullList == before.fullList && archived.top20 == before.top20
        }
        and: "FEAT-004 BV-131: archived rows carry their display-time power like live rows"
        board(team, first.seasonId).fullList.every { it.power != null }
        def opened = board(team)
        opened.seasonSequence == 2
        opened.top20.isEmpty()
        opened.fullList.every { it.games == 0 && it.points == 0 && it.rank == null }
        opened.fullList.collectEntries { [it.profileId, [it.careerPoints, it.careerTier]] } ==
                before.fullList.collectEntries { [it.profileId, [it.careerPoints, it.careerTier]] }
        ratings.currentRatings(ids) == ratingsBefore
    }

    def "test_BV-042 a team's close does not affect a second team even with shared player identity"() {
        given:
        def teamA = createTeam()
        def teamB = createTeam("standings-admin-other", "Other team")
        def shared = join(teamA)
        assert join(teamB) == shared
        def a = register(teamA, "Player A")
        def b = register(teamB, "Player B")
        def first = record(teamA, kickedOffMatch(teamA, [shared, a]), [shared], [a], 1, 0)
        def second = record(teamB, kickedOffMatch(teamB, [shared, b]), [shared], [b], 0, 1)
        assert awaitReaction(5000) { byId(board(teamA), shared).careerPoints == 3 &&
                byId(board(teamB), shared).careerTier == "BRONZE" }
        def before = boardBytes(teamB)

        when:
        body(end(teamA))

        then:
        awaitReaction(5000) { !board(teamA, first.seasonId).archivePending }
        withoutPower(json.readValue(boardBytes(teamB), Map)) == withoutPower(json.readValue(before, Map))
        seasonList(teamB)*.seasonId == [second.seasonId]
        byId(board(teamB), shared).careerPoints == 0
        read(teamB, first.seasonId).andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("SEASON_NOT_FOUND"))
        read(teamA, first.seasonId, "standings-outsider").andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
    }

    def "test_BV-052 delayed season archive ignores lagging projections and later-season writes; test_BV-043 freezes it after replay"() {
        given:
        def team = createTeam()
        def a = register(team, "Player A")
        def b = register(team, "Player B")
        def oldMatch = kickedOffMatch(team, [a, b])
        def newMatch = kickedOffMatch(team, [a, b])
        def resultEntered = new CountDownLatch(1)
        def allowResults = new CountDownLatch(1)
        def archiveEntered = new CountDownLatch(1)
        def allowArchive = new CountDownLatch(1)
        doAnswer { invocation ->
            resultEntered.countDown()
            assert allowResults.await(10, TimeUnit.SECONDS)
            invocation.callRealMethod()
        }.when(projections).refreshResultProjections(eq(uuid(team.id)), any(UUID))
        doAnswer { invocation ->
            archiveEntered.countDown()
            assert allowArchive.await(10, TimeUnit.SECONDS)
            invocation.callRealMethod()
        }.when(archives).archive(eq(uuid(team.id)), any(UUID))

        when:
        def oldResult = record(team, oldMatch, [a], [b], 2, 1)
        assert resultEntered.await(5, TimeUnit.SECONDS)
        def ended = body(end(team))
        assert archiveEntered.await(5, TimeUnit.SECONDS)
        def newResult = record(team, newMatch, [a], [b], 1, 2)

        then:
        oldResult.seasonId == ended.archivedSeasonId
        newResult.seasonId == ended.newSeasonId
        board(team, ended.archivedSeasonId).archivePending
        board(team).top20.isEmpty()

        when:
        allowArchive.countDown()

        then:
        awaitReaction(5000) {
            def archived = board(team, oldResult.seasonId)
            !archived.archivePending && archived.top20*.profileId == [a, b] &&
                    archived.top20*.rank == [1, 2] &&
                    archived.top20.collect { [it.games, it.wins, it.draws, it.losses, it.points,
                                              it.careerPoints, it.careerTier] } ==
                    [[1, 1, 0, 0, 3, 3, "BRONZE"], [1, 0, 0, 1, 0, 0, "BRONZE"]]
        }
        jdbc.queryForObject("SELECT count(*) FROM career_stats WHERE team_id = ?", Integer, uuid(team.id)) == 0

        when: "result events settle, then an admin corrects the ended season and events are redelivered"
        def before = boardBytes(team, oldResult.seasonId)
        allowResults.countDown()
        assert awaitReaction(5000) { board(team).top20*.profileId == [b, a] }
        send(put(resultRoute(team, oldMatch)), team.admin, [scoreA: 0, scoreB: 0, version: 0])
                .andExpect(status().isOk())
        assert awaitReaction(5000) { byId(board(team), a).careerPoints == 1 }
        replay(team, oldResult)
        redeliver(new SeasonEnded(uuid(oldResult.seasonId), uuid(team.id), 1, uuid(team.actor), NOW),
                oldResult.seasonId)

        then:
        withoutPower(json.readValue(boardBytes(team, oldResult.seasonId), Map)) ==
                withoutPower(json.readValue(before, Map))
        board(team).top20*.profileId == [b, a]
        byId(board(team), b).careerPoints == 4
        jdbc.queryForObject("SELECT season_id FROM match_results WHERE match_id = ?", UUID, uuid(newMatch)) ==
                uuid(ended.newSeasonId)

        cleanup:
        allowArchive?.countDown()
        allowResults?.countDown()
    }

    def "lifetime order survives deleting every result, opening an empty season, and replaying the deleted facts"() {
        given:
        def team = createTeam()
        def earlier = register(team, "Earlier")
        def later = register(team, "Later")
        def opponent = register(team, "Opponent")
        def firstMatch = kickedOffMatch(team, [earlier, opponent])
        def first = record(team, firstMatch, [earlier], [opponent], 2, 0)
        assert awaitReaction(5000) { byId(board(team), earlier).rank == 1 }
        def initialOrder = orderFor(team, earlier)
        send(delete(resultRoute(team, firstMatch)), team.admin).andExpect(status().isNoContent())
        assert awaitReaction(5000) {
            byId(board(team), earlier).careerTier == null && board(team).top20.isEmpty()
        }
        assert jdbc.queryForObject("SELECT count(*) FROM player_stats WHERE team_id = ?", Integer, uuid(team.id)) == 0
        replay(team, first)
        def ended = body(end(team))

        when: "the later player returns to the standings first"
        record(team, kickedOffMatch(team, [later, opponent]), [later], [opponent], 2, 0)
        assert awaitReaction(5000) { byId(board(team), later).rank == 1 }
        record(team, kickedOffMatch(team, [earlier, opponent]), [earlier], [opponent], 2, 0)

        then:
        awaitReaction(5000) {
            board(team).top20*.profileId == [earlier, later, opponent] &&
                    board(team).top20*.points == [3, 3, 0]
        }
        orderFor(team, earlier) == initialOrder
        orderFor(team, later) > initialOrder
        awaitReaction(5000) {
            def snapshot = board(team, ended.archivedSeasonId)
            !snapshot.archivePending && snapshot.top20.isEmpty() &&
                    snapshot.fullList.every { it.rank == null && it.careerTier == null }
        }
    }

    private Map createTeam(String admin = ADMIN, String name = "Test team") {
        def created = body(send(post("/api/teams"), admin, [name: name]), 201)
        [id: created.teamId, actor: created.members.find { it.mine }.profileId, admin: admin]
    }

    private String register(Map team, String name) {
        body(send(post("/api/teams/{teamId}/members", team.id), team.admin,
                [fullName: name, phone: "+4860000000" + registerSeq.incrementAndGet(), preferredPositions: ["GK"]]), 201).profileId
    }

    private String join(Map team) {
        def invite = body(send(post("/api/teams/{teamId}/invites", team.id), team.admin), 201)
        body(send(post("/api/teams/{teamId}/join/{token}", team.id, invite.rawToken), MEMBER), 201).profileId
    }

    private String kickedOffMatch(Map team, List<String> roster) {
        String id = body(send(post("/api/teams/{teamId}/matches", team.id), team.admin,
                [startsAt: "2026-09-05T18:30:00Z", durationMinutes: 90]), 201).id
        roster.each { profileId ->
            jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, '2026-08-28T10:00:00Z')",
                    uuid(id), uuid(profileId))
        }
        jdbc.update("""
                UPDATE matches SET starts_at = '2026-08-30T18:00:00Z', voting_closes_at = '2026-08-30T17:00:00Z',
                status = 'CONFIRMED', ballot_state = 'CLOSED', confirmed_at = '2026-08-29T18:00:00Z',
                confirmation_source = 'AUTO', confirmed_size = 10
                WHERE id = ?
                """, uuid(id))
        send(get("/api/teams/{teamId}/matches/{matchId}", team.id, id), team.admin).andExpect(status().isOk())
        id
    }

    private Map record(Map team, String match, List<String> a, List<String> b, int scoreA, int scoreB) {
        body(send(post(resultRoute(team, match)), team.admin, [scoreA: scoreA, scoreB: scoreB, sideA: a, sideB: b]),
                201) + [matchId: match]
    }

    private void seedResults(Map team, String season, String player, String name, String opponent,
                             int wins, int draws, int losses, int group) {
        jdbc.update("""
                WITH fixtures AS MATERIALIZED (
                    SELECT gen_random_uuid() AS id, n,
                           '2026-08-15T00:00:00Z'::timestamptz + (? * 10000 + n) * interval '1 second' AS stamp
                    FROM generate_series(1, ?) n
                ), inserted_matches AS (
                    INSERT INTO matches (id, team_id, starts_at, voting_closes_at, status,
                                         ballot_state, confirmed_size, confirmation_source,
                                         duration_minutes, created_by)
                    SELECT id, ?, stamp, stamp - interval '1 hour', 'CONFIRMED', 'CLOSED', 10,
                           'AUTO', 90, ? FROM fixtures
                    RETURNING id
                ), inserted_results AS (
                    INSERT INTO match_results (id, match_id, team_id, season_id, score_a, score_b,
                                               created_by, updated_by, created_at, updated_at)
                    SELECT f.id, m.id, ?, ?, CASE WHEN f.n <= ? THEN 1 ELSE 0 END,
                           CASE WHEN f.n > ? THEN 1 ELSE 0 END, ?, ?, f.stamp, f.stamp
                    FROM fixtures f JOIN inserted_matches m USING (id)
                    RETURNING id
                )
                INSERT INTO result_sides (result_id, profile_id, side, full_name)
                SELECT id, ?, 'A', ? FROM inserted_results
                UNION ALL
                SELECT id, ?, 'B', 'Opponent' FROM inserted_results
                """, group, wins + draws + losses, uuid(team.id), uuid(team.actor), uuid(team.id), uuid(season),
                wins, wins + draws, uuid(team.actor), uuid(team.actor), uuid(player), name, uuid(opponent))
    }

    private long orderFor(Map team, String profile) {
        jdbc.queryForObject("""
                SELECT registration_order FROM player_registration_orders WHERE team_id = ? AND profile_id = ?
                """, Long, uuid(team.id), uuid(profile))
    }

    private void replay(Map team, Map result) {
        redeliver(new ResultRecorded(uuid(result.resultId), uuid(team.id), uuid(result.seasonId),
                uuid(result.matchId), null, null, uuid(team.actor), NOW), result.resultId)
    }

    private void redeliver(Object event, String key) {
        tx.run {
            events.publish(event)
            null
        }
        assert awaitReaction(10_000) {
            jdbc.queryForObject("SELECT count(*) FROM event_publication WHERE serialized_event LIKE ?",
                    Integer, "%${key}%".toString()) == 0
        }
    }

    private String resultRoute(Map team, String match) {
        "/api/teams/${team.id}/matches/$match/result"
    }

    private ResultActions end(Map team, String admin = team.admin) {
        send(post("/api/teams/{teamId}/seasons/end", team.id), admin)
    }

    private List seasonList(Map team) {
        json.readValue(send(get("/api/teams/{teamId}/seasons", team.id), team.admin)
                .andExpect(status().isOk()).andReturn().response.contentAsString, List)
    }

    private Map board(Map team, String season = null) {
        json.readValue(boardBytes(team, season), Map)
    }

    private String boardBytes(Map team, String season = null, String viewer = team.admin) {
        read(team, season, viewer).andExpect(status().isOk()).andReturn().response.contentAsString
    }

    private ResultActions read(Map team, String season = null, String viewer = team.admin) {
        def request = get("/api/teams/{teamId}/leaderboard", team.id)
        if (season != null) {
            request.queryParam("seasonId", season)
        }
        viewer == null ? mvc.perform(request) : send(request, viewer)
    }

    /** The archived/live boards differ ONLY in the display-time power column
     *  once ratings re-settle (FEAT-004 D3/D4): compare everything but power. */
    private static Map withoutPower(Map board) {
        def copy = new LinkedHashMap(board)
        copy.top20 = board.top20.collect { row -> new LinkedHashMap(row.findAll { it.key != "power" }) }
        copy.fullList = board.fullList.collect { row -> new LinkedHashMap(row.findAll { it.key != "power" }) }
        copy
    }

    private Map byId(Map board, String profileId) {
        board.fullList.find { it.profileId == profileId }
    }

    private ResultActions send(def request, String actor, Map payload = null) {
        if (payload != null) {
            request.contentType("application/json").content(json.writeValueAsString(payload))
        }
        mvc.perform(request.with(JwtSupport.account(actor)))
    }

    private Map body(ResultActions actions, int responseStatus = 200) {
        json.readValue(actions.andExpect(status().is(responseStatus)).andReturn().response.contentAsString, Map)
    }

    private UUID uuid(String id) {
        UUID.fromString(id)
    }
}
