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
 * Black-box HTTP API integration over real PostgreSQL: the match/ballot
 * lifecycle — creation without a size input (DRAFT + OPEN), the
 * SOFT_LOCK/uneven rules, over-voting, the manual confirm rules (pre-close
 * SOFT_LOCK-only, post-close fill-in), the admin cancel and the immutable
 * terminal states.
 */
@AutoConfigureMockMvc
class MatchLifecycleIntegrationSpec extends PostgresIntegrationSpec {
    private final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()


    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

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

    /** A member joined through the admin's direct-add (no account). */
    String addDirectMember(String adminAccount, String teamId, String name) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + name + '","phone":"+486000000' + phoneSeq.incrementAndGet() + '"}'))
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

    def confirm(String adminAccount, String teamId, String matchId, String body) {
        def builder = post("/api/teams/" + teamId + "/matches/" + matchId + "/confirm")
                .with(JwtSupport.account(adminAccount))
        if (body != null) {
            builder = builder.contentType("application/json").content(body)
        }
        mvc.perform(builder)
    }

    def matchDetail(String account, String teamId, String matchId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
    }

    /** Time shift ONLY (never business state): moves the close behind the clock. */
    void shiftMatch(String matchId, String startsAt, String votingClosesAt) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse(startsAt), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse(votingClosesAt), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    // --- scenarios ---------------------------------------------------------

    def "a team admin creates a match: DRAFT + OPEN ballot, no size input, rules intact"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        when:
        def created = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-05T18:00:00Z","closesPreset":"ONE_HOUR","label":"Sunday game","durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString)

        then:
        created.get("status").textValue() == "DRAFT"
        created.get("ballotState").textValue() == "OPEN"
        !created.get("confirmed").booleanValue()
        created.get("confirmedSize").isNull()
        created.get("votingOpen").booleanValue()
        created.get("participantCount").intValue() == 0
        and: "the close instant derives from the close preset (start − one hour)"
        created.get("votingClosesAt").textValue() == "2026-09-05T17:00:00Z"
        created.get("matchEndInstant").textValue() == "2026-09-05T19:30:00Z"
        and: "the retired size input is simply ignored (no 4xx, no size stored)"
        def ignoredSizeId = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-06T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
        matchDetail("admin-1", teamId, ignoredSizeId).get("confirmedSize").isNull()
        and: "the duration and kick-off rules hold"
        mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-06T18:00:00Z","durationMinutes":95}'))
                .andExpect(status().is4xxClientError())
        mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-06T18:00:00Z","durationMinutes":90,"closesPreset":"THREE_HOURS"}'))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
    }

    def "a vote reaching the smallest preset marks SOFT_LOCKED; an uneven withdrawal returns OPEN"() {
        given: "a team with twelve members and a future match"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..12).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')

        when: "ten members vote — the smallest active preset"
        (1..10).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }

        then:
        def softLocked = matchDetail("member-1", teamId, matchId)
        softLocked.get("ballotState").textValue() == "SOFT_LOCKED"
        softLocked.get("participantCount").intValue() == 10

        when: "an eleventh and twelfth vote arrive — over-voting stays possible"
        optIn("member-11", teamId, matchId).andExpect(status().isCreated())
        optIn("member-12", teamId, matchId).andExpect(status().isCreated())

        then:
        matchDetail("member-1", teamId, matchId).get("participantCount").intValue() == 12

        when: "a withdrawal drops the count below the met preset — the uneven rule"
        optOut("member-12", teamId, matchId).andExpect(status().isNoContent())
        optOut("member-11", teamId, matchId).andExpect(status().isNoContent())
        optOut("member-10", teamId, matchId).andExpect(status().isNoContent())

        then:
        def open = matchDetail("member-1", teamId, matchId)
        open.get("ballotState").textValue() == "OPEN"
        open.get("participantCount").intValue() == 9
    }

    def "votes are ordered by vote time and the timestamps are visible to every teammate"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')
        optIn("member-3", teamId, matchId).andExpect(status().isCreated())
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())

        when:
        def detail = matchDetail("member-2", teamId, matchId)

        then: "the voters list carries every vote with its visible timestamp"
        def voters = detail.get("voters")
        voters.size() == 2
        voters.collect { it.get("profileId").textValue() }.toSet() ==
                [myProfileIdOf("member-3", teamId), myProfileIdOf("member-1", teamId)].toSet()
        voters.every { it.get("votedAt").textValue() == "2026-09-01T10:00:00Z" }
        and: "a non-voting teammate sees the same voters"
        matchDetail("member-1", teamId, matchId).get("voters").size() == 2
    }

    def "manual confirmation before the close requires a SOFT_LOCKED ballot and closes it early"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..11).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')

        expect: "an OPEN ballot cannot be confirmed before the close (owner-confirmed)"
        confirm("admin-1", teamId, matchId, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_CONFIRM_REQUIRES_SOFT_LOCK"))

        when: "the preset is met"
        (1..10).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        def confirmed = confirm("admin-1", teamId, matchId, null)

        then:
        confirmed.andExpect(status().isOk())
        def detail = matchDetail("admin-1", teamId, matchId)
        detail.get("status").textValue() == "CONFIRMED"
        detail.get("confirmationSource").textValue() == "MANUAL"
        detail.get("ballotState").textValue() == "CLOSED"
        detail.get("confirmedSize").intValue() == 10
        and: "the closed ballot rejects votes"
        optIn("member-11", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("VOTING_CLOSED"))
        and: "re-confirming is rejected — the columns are never re-stamped"
        confirm("admin-1", teamId, matchId, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_ALREADY_CONFIRMED"))
    }

    def "after the close time the fill-in flow confirms through non-voting members and guests"() {
        given: "a future match whose close instant is shifted behind the clock after the votes"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }
        def fillerA = addDirectMember("admin-1", teamId, "Filler A")
        def fillerB = addDirectMember("admin-1", teamId, "Filler B")
        def fillers = (1..6).collect { addDirectMember("admin-1", teamId, "Extra " + it) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90}')
        (1..3).each { optIn("member-" + it, teamId, matchId).andExpect(status().isCreated()) }
        // time shift ONLY: the close instant moves behind the clock
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")

        when: "the close time closes the ballot regardless of count"
        closeJobs.runDue()
        def closed = matchDetail("admin-1", teamId, matchId)
        closed.get("ballotState").textValue() == "CLOSED"
        closed.get("status").textValue() == "DRAFT"

        then: "a fill-in that misses every preset is an honest rejection"
        confirm("admin-1", teamId, matchId,
                '{"additionalMembers":["' + fillerA + '","' + fillerB + '"],"guests":1}')
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_SIZE_NOT_A_PRESET"))
        matchDetail("admin-1", teamId, matchId).get("status").textValue() == "DRAFT"

        when: "the fill-in reaches exactly the preset (3 voters + 6 fillers + 1 guest = 10)"
        def fillerJson = fillers.collect { '"' + it + '"' }.join(",")
        confirm("admin-1", teamId, matchId,
                '{"additionalMembers":[' + fillerJson + '],"guests":1}')
                .andExpect(status().isOk())

        then:
        def confirmed = matchDetail("admin-1", teamId, matchId)
        confirmed.get("status").textValue() == "CONFIRMED"
        confirmed.get("confirmationSource").textValue() == "MANUAL"
        confirmed.get("confirmedSize").intValue() == 10
        confirmed.get("ballotState").textValue() == "CLOSED"
        and: "the fill-in roster REPLACES the close record with a NEW closedAt (the confirm instant)"
        jdbc.queryForObject("SELECT count(*) FROM match_ballot_closes WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 1
        jdbc.queryForObject("SELECT closed_at FROM match_ballot_closes WHERE match_id = ?",
                OffsetDateTime.class, UUID.fromString(matchId))
                == OffsetDateTime.parse("2026-09-01T10:00:00Z")
        jdbc.queryForObject("SELECT jsonb_array_length(roster) FROM match_ballot_closes WHERE match_id = ?",
                Integer.class, UUID.fromString(matchId)) == 10
        jdbc.queryForObject("SELECT count(*) FROM match_ballot_closes c, "
                + "jsonb_array_elements(c.roster) e "
                + "WHERE c.match_id = ? AND e->>'role' = 'GUEST' AND (e->>'profileId') IS NULL",
                Integer.class, UUID.fromString(matchId)) == 1
        and: "the republished close event is committed"
        awaitReaction(5000) {
            jdbc.queryForObject("SELECT count(*) FROM event_publication", Integer) == 0
        }
    }

    def "the admin cancels a DRAFT or CONFIRMED match before start and the ballot closes immediately"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","durationMinutes":90}')

        when: "a member voted, then the admin cancels the DRAFT match"
        optIn("member-1", teamId, matchId).andExpect(status().isCreated())
        def cancelled = mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString

        then:
        def detail = json.readTree(cancelled)
        detail.get("status").textValue() == "CANCELLED"
        !detail.get("cancelledAt").isNull()
        detail.get("ballotState").textValue() == "CLOSED"
        and: "further votes are rejected and the match is immutable"
        optIn("member-2", teamId, matchId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("VOTING_CLOSED"))
        confirm("admin-1", teamId, matchId, null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_IMMUTABLE"))
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath('$.title').value("MATCH_IMMUTABLE"))

        when: "a confirmed match cancels too (its ballot is already CLOSED)"
        def confirmedId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-06T18:00:00Z","durationMinutes":90}')
        (1..10).each { optIn("member-" + it, teamId, confirmedId).andExpect(status().isCreated()) }
        confirm("admin-1", teamId, confirmedId, null).andExpect(status().isOk())

        then:
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + confirmedId + "/cancel")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isOk())
        matchDetail("admin-1", teamId, confirmedId).get("status").textValue() == "CANCELLED"
        and: "a non-admin cannot cancel"
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + confirmedId + "/cancel")
                .with(JwtSupport.account("member-1")))
                .andExpect(status().isForbidden())
    }

    // --- helpers -----------------------------------------------------------

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }
}
