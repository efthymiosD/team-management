package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import jakarta.persistence.EntityManagerFactory
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import org.hibernate.SessionFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box HTTP API integration over real PostgreSQL (single baseline
 * migration): the member-facing match list + detail — the teammates-only
 * gate, the extended MatchView, the pre-kickoff live count vs the
 * post-kickoff frozen snapshot and the batched loads (no N+1, proven
 * via Hibernate query statistics).
 */
@AutoConfigureMockMvc
class MatchListingIntegrationSpec extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    EntityManagerFactory entityManagerFactory

    @DynamicPropertySource
    static void hibernateStatistics(DynamicPropertyRegistry registry) {
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true")
    }

    void cleanup() {
        truncate("matches", "match_ballots", "match_participant_snapshots",
                "team_invites", "team_memberships", "player_profiles", "teams")
    }

    // --- helpers -----------------------------------------------------------

    String teamIdOf(String adminAccount, String name) {
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("teamId").textValue()
    }

    /** A real claimed PLAYER member: joins through a fresh one-time invite. */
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

    /** Admin-registers a pending member; returns the profile id. */
    String registerMember(String adminAccount, String teamId, String fullName) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"fullName":"' + fullName + '","preferredPositions":["GK"],"phone":"+48 600 000 000"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("profileId").textValue()
    }

    /** The acting account's own member row in the team view. */
    def myMemberOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members").find { it.get("mine").booleanValue() }
    }

    def performCreate(String account, String teamId, String body) {
        mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(body))
    }

    def performList(String account, String teamId) {
        mvc.perform(get("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(account)))
    }

    def performDetail(String account, String teamId, String matchId) {
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account(account)))
    }

    String createdMatchId(String account, String teamId, String body) {
        json.readTree(performCreate(account, teamId, body)
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    private int listQueryCount(String account, String teamId) {
        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory)
        sessionFactory.statistics.clear()
        performList(account, teamId).andExpect(status().isOk())
        sessionFactory.statistics.queryExecutionCount
    }

    // --- scenarios ---------------------------------------------------------

    def "a member sees the team's matches closest kick-off first with the live state"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","label":"Sunday game","requiredTeamSize":12,"durationMinutes":90}')
                .andExpect(status().isCreated())
        performCreate("admin-1", teamId,
                '{"startsAt":"2026-09-02T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                .andExpect(status().isCreated())

        when:
        def list = json.readTree(performList("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)

        then: "closest kick-off first"
        list.size() == 2
        list.get(0).get("startsAt").textValue() == "2026-09-02T18:00:00Z"
        list.get(1).get("startsAt").textValue() == "2026-09-05T18:00:00Z"
        and: "the full member-facing view per match"
        list.get(0).get("label").isNull()
        list.get(1).get("label").textValue() == "Sunday game"
        list.get(0).get("votingClosesAt").textValue() == "2026-09-02T18:00:00Z"
        list.get(1).get("votingClosesAt").textValue() == "2026-09-05T18:00:00Z"
        list.get(0).get("requiredTeamSize").intValue() == 10
        list.get(0).get("sideStructure").textValue() == "5 v 5"
        list.get(1).get("sideStructure").textValue() == "6 v 6"
        list.get(0).get("votingOpen").booleanValue()
        !list.get(0).get("confirmed").booleanValue()
        list.get(0).get("confirmationSource").isNull()
        !list.get(0).get("myBallot").booleanValue()
        list.get(0).get("participantCount").intValue() == 0
        and: "pre-kickoff the participants array is absent — the live count is the state"
        list.get(0).get("participants").isNull()
    }

    def "the detail view shows the viewer's ballot and the live opt-in count"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def viewerProfileId = myMemberOf("member-1", teamId).get("profileId").textValue()
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(viewerProfileId),
                OffsetDateTime.ofInstant(Instant.parse("2026-09-01T09:00:00Z"), ZoneOffset.UTC))

        expect:
        def match = json.readTree(performDetail("member-1", teamId, matchId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        match.get("id").textValue() == matchId
        match.get("myBallot").booleanValue()
        match.get("participantCount").intValue() == 1
        match.get("votingOpen").booleanValue()
        match.get("participants").isNull()
    }

    def "reads are teammates-only and honest about unknown or foreign matches"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        def otherTeamId = teamIdOf("admin-2", "FC Athena")
        def foreignMatchId = createdMatchId("admin-2", otherTeamId,
                '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')

        expect: "a non-member is rejected on the list and the detail"
        performList("outsider-1", teamId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        performDetail("outsider-1", teamId, matchId)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath('$.title').value("NOT_TEAM_MEMBER"))
        and: "an unknown match id is MATCH_NOT_FOUND"
        performDetail("member-1", teamId, UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("MATCH_NOT_FOUND"))
        and: "another team's match behind this team's URL is a 404, never a leak"
        performDetail("member-1", teamId, foreignMatchId)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath('$.title').value("MATCH_NOT_FOUND"))
    }

    def "post-kickoff the detail shows the frozen participants instead of a live count"() {
        given: "a match whose kick-off is in the past (fixed clock 2026-09-01T10:00:00Z)"
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        def viewer = myMemberOf("member-1", teamId)
        def viewerProfileId = viewer.get("profileId").textValue()
        def petrProfileId = registerMember("admin-1", teamId, "Petr Novak")
        def matchId = createdMatchId("admin-1", teamId,
                '{"startsAt":"2026-09-08T15:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T17:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        and: "seeded ballots + the frozen snapshot rows (the finalization writes them lazily —\n        with the locked_at marker the same tx sets, since a persisted snapshot\n        implies a locked match)"
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(petrProfileId),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T10:00:00Z"), ZoneOffset.UTC))
        jdbc.update("INSERT INTO match_ballots (match_id, profile_id, voted_at) VALUES (?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(viewerProfileId),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T11:00:00Z"), ZoneOffset.UTC))
        jdbc.update("UPDATE matches SET locked_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T18:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        jdbc.update("INSERT INTO match_participant_snapshots "
                + "(match_id, profile_id, full_name, voted_at) VALUES (?, ?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(petrProfileId), "Petr Novak",
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T10:00:00Z"), ZoneOffset.UTC))
        jdbc.update("INSERT INTO match_participant_snapshots "
                + "(match_id, profile_id, full_name, voted_at) VALUES (?, ?, ?, ?)",
                UUID.fromString(matchId), UUID.fromString(viewerProfileId),
                viewer.get("fullName").textValue(),
                OffsetDateTime.ofInstant(Instant.parse("2026-08-30T11:00:00Z"), ZoneOffset.UTC))

        expect:
        def match = json.readTree(performDetail("member-1", teamId, matchId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        !match.get("votingOpen").booleanValue()
        match.get("confirmed").booleanValue() == false
        match.get("myBallot").booleanValue()
        match.get("participantCount").intValue() == 2
        and: "the participants are the frozen snapshot, opt-in order, exact instants"
        def participants = match.get("participants")
        participants.size() == 2
        participants.get(0).get("profileId").textValue() == petrProfileId
        participants.get(0).get("fullName").textValue() == "Petr Novak"
        participants.get(0).get("votedAt").textValue() == "2026-08-30T10:00:00Z"
        participants.get(1).get("profileId").textValue() == viewerProfileId
        participants.get(1).get("votedAt").textValue() == "2026-08-30T11:00:00Z"
        and: "the list exposes the same frozen view for the kicked-off match"
        def list = json.readTree(performList("member-1", teamId)
                .andExpect(status().isOk())
                .andReturn().response.contentAsString)
        list.get(0).get("participants").size() == 2
    }

    def "listing batch-loads: the query count does not grow with the match count"() {
        given:
        def teamId = teamIdOf("admin-1", "FC Dynamo")
        addMember("admin-1", "member-1", teamId)
        2.times {
            performCreate("admin-1", teamId,
                    '{"startsAt":"2026-09-05T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                    .andExpect(status().isCreated())
        }
        def queriesWithTwo = listQueryCount("member-1", teamId)
        2.times {
            performCreate("admin-1", teamId,
                    '{"startsAt":"2026-09-06T18:00:00Z","requiredTeamSize":10,"durationMinutes":90}')
                    .andExpect(status().isCreated())
        }
        def queriesWithFour = listQueryCount("member-1", teamId)

        expect: "double the matches, zero additional queries (no N+1)"
        queriesWithTwo > 0
        queriesWithFour == queriesWithTwo
    }
}
