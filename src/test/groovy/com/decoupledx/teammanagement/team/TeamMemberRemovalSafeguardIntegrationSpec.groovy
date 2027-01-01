package com.decoupledx.teammanagement.team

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
 * Black-box integration over real PostgreSQL: the member-removal safeguard
 * (REQ-23) — removals are REJECTED with the honest business error while the
 * team owns an unresolved match (status DRAFT or CONFIRMED, regardless of
 * start time) and write nothing; a team whose matches are all
 * COMPLETED/CANCELLED permits the removal, and the removal is a pure
 * team-module operation whose historical rows are RETAINED (snapshotted
 * names) — no match-module reaction, no event, no state change.
 */
@AutoConfigureMockMvc
class TeamMemberRemovalSafeguardIntegrationSpec extends PostgresIntegrationSpec {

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

    // --- scenarios ---------------------------------------------------------

    def "a DRAFT match — even past its start — blocks the removal with the honest error and writes nothing"() {
        given: "a team with a member and an unconfirmed match whose start already passed"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90}')
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        // time shift ONLY: the start AND close move behind the clock — the
        // match stays DRAFT until the auto-cancel tick settles it
        shiftMatch(matchId, "2026-08-31T09:00:00Z", "2026-08-30T09:00:00Z")
        def removed = myProfileIdOf("member-1", teamId)

        when:
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removed)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MEMBER_REMOVAL_BLOCKED"))

        then: "nothing was written — the membership, the ballot and the match state survive"
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(teamId), UUID.fromString(removed)) == 1
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 1
        jdbc.queryForObject("SELECT status FROM matches WHERE id = ?",
                String.class, UUID.fromString(matchId)) == "DRAFT"
        and: "no domain event left the removal"
        jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
    }

    def "a CONFIRMED match blocks the removal too"() {
        given: "a team with a confirmed match"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90}')
        (1..10).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")
        closeJobs.runDue()
        assert mvcDetail(teamId, matchId).get("status").textValue() == "CONFIRMED"
        def removed = myProfileIdOf("member-3", teamId)

        when:
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removed)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MEMBER_REMOVAL_BLOCKED"))

        then: "the removal wrote nothing — the match stays CONFIRMED, the ballot intact"
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(teamId), UUID.fromString(removed)) == 1
        jdbc.queryForObject("SELECT status FROM matches WHERE id = ?",
                String.class, UUID.fromString(matchId)) == "CONFIRMED"
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 10
    }

    def "another team's unresolved match does not block this team's removal"() {
        given: "two teams; only team B owns an unresolved match"
        def teamA = teamIdOf("admin-a", "FC Freedom")
        def teamB = teamIdOf("admin-b", "FC Bound")
        addMember("admin-a", "member-a", teamA)
        def blockedMatchId = createdMatchId("admin-b", teamB,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')
        def removed = myProfileIdOf("member-a", teamA)

        when:
        mvc.perform(delete("/api/teams/" + teamA + "/members/" + removed)
                .with(JwtSupport.account("admin-a")))
                .andExpect(status().isNoContent())

        then: "the removal succeeded despite team B's unresolved match (per-team scoping)"
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(teamA), UUID.fromString(removed)) == 0
        jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
    }

    def "an imported unclaimed member is safeguarded like any member (FEAT-003)"() {
        given: "a batch-imported member and an unresolved DRAFT match"
        def teamId = teamIdOf("admin-1", "FC Imported")
        def outcome = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"players":[{"fullName":"Imported Nick","phone":"+306945550021"}]}'))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        def removed = outcome.get("imported").get(0).get("profileId").textValue()
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')

        when: "the removal runs while the team owns an unresolved match"
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removed)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MEMBER_REMOVAL_BLOCKED"))

        then: "nothing was written — the imported membership and claim code survive"
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(teamId), UUID.fromString(removed)) == 1
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE id = ? AND claim_token_hash IS NOT NULL",
                Integer.class, UUID.fromString(removed)) == 1
    }

    def "a team whose matches are all COMPLETED or CANCELLED permits the removal"() {        given: "a cancelled match and a completed match on the same team"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        def cancelledId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + cancelledId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())

        def completedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T18:00:00Z","durationMinutes":90}')
        (1..10).each { optIn("member-" + it, teamId, completedId).andExpect(status().isCreated()) }
        // time shift ONLY: the close instant moves behind the clock, then the
        // worker auto-confirms (SOFT_LOCKED, largest met preset)
        shiftMatch(completedId, "2026-09-06T18:00:00Z", "2026-08-31T18:00:00Z")
        closeJobs.runDue()
        assert mvcDetail(teamId, completedId).get("status").textValue() == "CONFIRMED"
        def voterA = myProfileIdOf("member-1", teamId)
        def voterB = myProfileIdOf("member-2", teamId)
        // the match has ended: shift the start (time only), materialize the
        // kick-off snapshot and record the result
        shiftMatch(completedId, "2026-08-31T09:00:00Z", "2026-08-30T09:00:00Z")
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + completedId)
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isOk())
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + completedId + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":3,"scoreB":1,'
                        + '"sideA":["' + voterA + '"],"sideB":["' + voterB + '"]}'))
                .andExpect(status().isCreated())
        assert mvcDetail(teamId, completedId).get("status").textValue() == "COMPLETED"

        when: "the voter is removed with every match resolved"
        def removed = voterB
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + removed)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isNoContent())

        then: "the removal wrote nothing to the match module (BV-113) — the rows are retained"
        jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        jdbc.queryForObject("SELECT count(*) FROM match_ballots WHERE match_id = ? AND profile_id = ?",
                Integer.class, UUID.fromString(completedId), UUID.fromString(removed)) == 1
        jdbc.queryForObject("SELECT count(*) FROM match_participant_snapshots WHERE match_id = ? "
                + "AND profile_id = ?", Integer.class,
                UUID.fromString(completedId), UUID.fromString(removed)) == 1
        jdbc.queryForObject("""
                SELECT count(*) FROM result_sides rs
                JOIN match_results mr ON mr.id = rs.result_id
                WHERE mr.match_id = ? AND rs.profile_id = ?
                """, Integer.class, UUID.fromString(completedId), UUID.fromString(removed)) == 1
        jdbc.queryForObject("""
                SELECT count(*) FROM match_ballot_closes c, jsonb_array_elements(c.roster) e
                WHERE c.match_id = ? AND e->>'profileId' = CAST(? AS TEXT)
                """, Integer.class, UUID.fromString(completedId), removed) == 1
        and: "the recorded history still names the removed member (snapshotted)"
        jdbc.queryForObject("""
                SELECT rs.full_name FROM result_sides rs
                JOIN match_results mr ON mr.id = rs.result_id
                WHERE mr.match_id = ? AND rs.profile_id = ?
                """, String.class, UUID.fromString(completedId), UUID.fromString(removed)) != null
    }

    private def mvcDetail(String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }
}
