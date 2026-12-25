package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.match.adapter.api.MatchApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import jakarta.persistence.EntityManagerFactory
import org.hibernate.SessionFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * The cross-team aggregate: the viewer's
 * CURRENT teams' matches with attribution + admin flags + myBallot (removed
 * teams excluded by construction), the teamIds filter composition,
 * needsMyVoteCount + the hero derivation, the remaining-slots endpoint and
 * the batch discipline (no N+1 — Hibernate query statistics). The aggregate
 * is consumed through MatchApi (the module's export; the ST-10 webui page
 * rides it).
 */
@AutoConfigureMockMvc
class MyMatchesIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchApi matchApi

    @Autowired
    EntityManagerFactory entityManagerFactory

    @DynamicPropertySource
    static void hibernateStatistics(DynamicPropertyRegistry registry) {
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true")
    }

    def cleanup() {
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

    String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    void optIn(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
                .andExpect(status().isCreated())
    }

    void seedBallot(String matchId, String profileId) {
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, now())",
                UUID.fromString(matchId), UUID.fromString(profileId))
    }

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    def slots(String account, String teamId, String date) {
        mvc.perform(get("/api/teams/" + teamId + "/kick-off-slots")
                .with(JwtSupport.account(account))
                .param("date", date))
    }

    // --- scenarios ---------------------------------------------------------

    def "the aggregate lists the viewer's current teams' matches with attribution"() {
        given: "the viewer belongs to TWO teams, each with a match; a logo is set on team A"
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        def teamB = teamIdOf("admin-2", "FC Athena")
        addMember("admin-1", "member-1", teamA)
        addMember("admin-2", "member-1", teamB)
        jdbc.update("UPDATE teams SET logo_path = '/uploads/logo-a.png' WHERE id = ?",
                UUID.fromString(teamA))
        def matchA = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def matchB = createdMatchId("admin-2", teamB,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":12,"durationMinutes":90}')
        optIn("member-1", teamA, matchA)

        when: "the viewer reads the aggregate"
        def info = asViewer("member-1", { matchApi.listMyMatches(null) })
        then: "both teams' matches appear with attribution + admin flags + myBallot"
        info.matches().size() == 2
        def rowA = info.matches().find { it.match().id().toString() == matchA }
        def rowB = info.matches().find { it.match().id().toString() == matchB }
        rowA.teamId().toString() == teamA
        rowA.teamName() == "FC Dynamo"
        rowA.teamLogoPath() == "/uploads/logo-a.png"
        !rowA.isAdmin()
        rowA.match().myBallot()
        rowB.teamName() == "FC Athena"
        rowB.teamLogoPath() == null
        !rowB.isAdmin()
        !rowB.match().myBallot()
        and: "kick-off ascending across teams"
        info.matches()[0].match().id().toString() == matchA

        when: "the viewer is REMOVED from team A (hard membership delete)"
        def viewerProfileId = myProfileIdOf("member-1", teamA)
        mvc.perform(delete("/api/teams/" + teamA + "/members/" + viewerProfileId)
                .with(JwtSupport.account("admin-1"))).andExpect(status().isNoContent())
        def after = asViewer("member-1", { matchApi.listMyMatches(null) })
        then: "the removed team's match no longer appears (removed teams excluded)"
        after.matches().size() == 1
        after.matches()[0].teamId().toString() == teamB
    }

    def "the teamIds filter intersects with the membership; unknown ids are ignored"() {
        given: "the viewer in two teams, one match each; a FOREIGN team's match exists"
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        def teamB = teamIdOf("admin-2", "FC Athena")
        addMember("admin-1", "member-1", teamA)
        addMember("admin-2", "member-1", teamB)
        createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        createdMatchId("admin-2", teamB,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def foreignTeam = teamIdOf("admin-3", "Outsiders FC")

        when: "the filter names one of the viewer's teams"
        def filtered = asViewer("member-1", { matchApi.listMyMatches([UUID.fromString(teamA)]) })
        then:
        filtered.matches().size() == 1
        filtered.matches()[0].teamId().toString() == teamA

        when: "the filter mixes a member team with a FOREIGN team id"
        def mixed = asViewer("member-1", { matchApi.listMyMatches([UUID.fromString(teamB), UUID.fromString(foreignTeam)]) })
        then: "the foreign id is ignored — the remaining filter applies"
        mixed.matches().size() == 1
        mixed.matches()[0].teamId().toString() == teamB

        when: "the filter intersects to EMPTY (only foreign ids)"
        def empty = asViewer("member-1", { matchApi.listMyMatches([UUID.fromString(foreignTeam)]) })
        then:
        empty.matches().isEmpty()
        empty.needsMyVoteCount() == 0
        empty.nextMatch() == null
    }

    def "needsMyVoteCount and the hero derive from the aggregate state"() {
        given: "three open matches (one already voted), one confirmed-and-voted, one STARTED"
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamA)
        def openUnvoted = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def openVoted = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamA, openVoted)
        def confirmedVoted = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-07T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        optIn("member-1", teamA, confirmedVoted)
        seedConfirmation(confirmedVoted)
        def started = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedBallot(started, myProfileIdOf("member-1", teamA))
        shiftToPast(started)

        when:
        def info = asViewer("member-1", { matchApi.listMyMatches(null) })
        then: "needsMyVote counts OPEN ∧ ¬myBallot only"
        info.needsMyVoteCount() == 1
        and: "the hero is the EARLIEST kick-off among NON-STARTED matches"
        info.nextMatch().match().id().toString() == openUnvoted

        when: "every match has kicked off"
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC))
        def allStarted = asViewer("member-1", { matchApi.listMyMatches(null) })
        then: "the hero degrades to null"
        allStarted.nextMatch() == null
        allStarted.needsMyVoteCount() == 0
    }

    def "a kicked-off unlocked match in the batch finalizes on the aggregate"() {
        given:
        def teamA = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamA)
        def matchId = createdMatchId("admin-1", teamA,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        seedBallot(matchId, myProfileIdOf("member-1", teamA))
        shiftToPast(matchId)

        when:
        def info = asViewer("member-1", { matchApi.listMyMatches(null) })
        then: "the lazy finalization ran: locked + the frozen snapshot rides the view"
        jdbc.queryForObject("SELECT locked_at IS NOT NULL FROM matches WHERE id = ?",
                Boolean.class, UUID.fromString(matchId))
        info.matches()[0].match().participants().size() == 1
    }

    def "the remaining-slots endpoint: today remaining, future full, past empty"() {
        // Fixed clock 2026-09-01T10:00:00Z = 12:00 Warsaw; window 10:00–22:00.
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)

        expect: "a future date offers the FULL list (24 slots) as a bare array"
        def future = slots("member-1", teamId, "2026-09-05")
                .andExpect(status().isOk())
                .andExpect(content().json('["10:00","10:30","11:00","11:30","12:00","12:30",'
                        + '"13:00","13:30","14:00","14:30","15:00","15:30","16:00","16:30","17:00",'
                        + '"17:30","18:00","18:30","19:00","19:30","20:00","20:30","21:00","21:30"]'))
                .andReturn().response.contentAsString
        and: "today offers only the slots strictly after 12:00 Warsaw"
        def today = json.readTree(slots("member-1", teamId, "2026-09-01")
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        today.size() == 19
        today.get(0).textValue() == "12:30"
        and: "a past date offers nothing"
        slots("member-1", teamId, "2026-08-31")
                .andExpect(status().isOk())
                .andExpect(content().json("[]"))
    }

    def "the slots endpoint is member-gated and honest about a bad date"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")

        expect: "a non-member is 403 NOT_TEAM_MEMBER"
        slots("outsider-1", teamId, "2026-09-05")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "an ABSENT date is a 400 VALIDATION_FAILED"
        mvc.perform(get("/api/teams/" + teamId + "/kick-off-slots")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
        and: "an UNPARSEABLE date likewise"
        slots("admin-1", teamId, "not-a-date")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))
    }

    def "the aggregate batches: the query count does not grow with team or match count"() {
        given: "two teams with one match each, then four teams with two matches"
        def first = teamIdOf("admin-1", "FC Dynamo")
        def second = teamIdOf("admin-2", "FC Athena")
        addMember("admin-1", "member-1", first)
        addMember("admin-2", "member-1", second)
        createdMatchId("admin-1", first,
                '{"startsAt":"2026-09-05T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        createdMatchId("admin-2", second,
                '{"startsAt":"2026-09-06T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def queriesWithTwo = aggregateQueryCount()
        def third = teamIdOf("admin-3", "Outsiders FC")
        def fourth = teamIdOf("admin-4", "Veterans FC")
        addMember("admin-3", "member-1", third)
        addMember("admin-4", "member-1", fourth)
        createdMatchId("admin-3", third,
                '{"startsAt":"2026-09-07T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        createdMatchId("admin-4", fourth,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def queriesWithFour = aggregateQueryCount()

        expect: "double the teams AND the matches — zero additional queries (no N+1)"
        queriesWithTwo > 0
        queriesWithFour == queriesWithTwo
    }

    /**
     * The aggregate is a request-scoped me-variant (ADR-0002): a direct
     * MatchApi call carries the acting principal exactly as the webui
     * request would.
     */
    private <T> T asViewer(String account, Closure<T> call) {
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(account)
                .claim("preferred_username", account)
                .claim("email", account + "@example.com")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .build()
        var previous = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication()
        org.springframework.security.core.context.SecurityContextHolder.getContext()
                .authentication = new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(
                jwt, org.springframework.security.core.authority.AuthorityUtils
                        .createAuthorityList("ROLE_MEMBER"), account)
        try {
            return call()
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.getContext()
                    .authentication = previous
        }
    }

    private int aggregateQueryCount() {
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory)
        sessionFactory.statistics.clear()
        asViewer("member-1", { matchApi.listMyMatches(null) })
        sessionFactory.statistics.queryExecutionCount
    }

    /** Simulates the clock advancing past kick-off (the past rule means a
     *  past match can only exist by shifting). */
    void shiftToPast(String matchId) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    void seedConfirmation(String matchId) {
        jdbc.update("UPDATE matches SET confirmed_at = now(), confirmation_source = 'QUORUM' "
                + "WHERE id = ?", UUID.fromString(matchId))
    }
}
