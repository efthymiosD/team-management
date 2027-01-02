package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

/**
 * Shared fixtures for the member-facing history REST boundary (the base also
 * carries the FEAT-004 power specs so they share one cached context per
 * property set).
 */
@AutoConfigureMockMvc
abstract class MatchHistoryFixtures extends PostgresIntegrationSpec {

    protected final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    @Autowired
    PlayerProfileApi players

    void cleanup() {
        truncate("teams", "team_memberships", "team_invites", "player_profiles")
    }

    // --- fixtures ----------------------------------------------------------

    protected String teamIdOf(String adminAccount, String name) {
        def body = mvc.perform(post("/api/teams")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"name":"' + name + '"}'))
                .andReturn().response.contentAsString
        json.readTree(body).get("teamId").textValue()
    }

    protected void addMember(String adminAccount, String memberAccount, String teamId) {
        def body = mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account(adminAccount)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn().response.contentAsString
        mvc.perform(post("/api/teams/" + teamId + "/join/"
                + json.readTree(body).get("rawToken").textValue())
                .with(JwtSupport.account(memberAccount)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
    }

    protected String createdMatchId(String adminAccount, String teamId, String body) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    protected def optIn(String account, String teamId, String matchId) {
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                .with(JwtSupport.account(account)))
    }

    protected String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    /** Time shift ONLY (never business state). */
    protected void shiftMatch(String matchId, String startsAt, String votingClosesAt) {
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(Instant.parse(startsAt), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(Instant.parse(votingClosesAt), ZoneOffset.UTC),
                UUID.fromString(matchId))
    }

    /** A played-and-recorded match: 10 voters auto-confirmed at close, then the result. */
    protected String playedMatch(String teamId, String admin, int scoreA, int scoreB,
                                 int guestsA = 0, int guestsB = 0) {
        def matchId = createdMatchId(admin, teamId,
                '{"startsAt":"2026-09-01T18:00:00Z","durationMinutes":90,"label":"Sunday game"}')
        (1..10).each { optIn("member-" + it, teamId, matchId).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()) }
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }
        shiftMatch(matchId, "2026-09-01T18:00:00Z", "2026-08-31T18:00:00Z")
        closeJobs.runDue()
        shiftMatch(matchId, "2026-08-31T09:00:00Z", "2026-08-30T09:00:00Z")
        mvc.perform(get("/api/teams/" + teamId + "/matches/" + matchId)
                .with(JwtSupport.account("member-1")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
        mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/result")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content('{"scoreA":' + scoreA + ',"scoreB":' + scoreB + ',"guestsA":' + guestsA
                        + ',"guestsB":' + guestsB + ','
                        + '"sideA":["' + voters.take(5).join('","') + '"],'
                        + '"sideB":["' + voters.drop(5).join('","') + '"]}'))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
        matchId
    }

    /** The batched canonical power of one side's participant ids (the test's
     *  own cross-check of what the read should sum, alias-aware). */
    protected int sidePowerSum(List<String> profileIds) {
        def ids = profileIds.collect { UUID.fromString(it) }
        def aliases = players.ratingAliases(ids)
        def canonical = ids.collect { aliases.getOrDefault(it, it) }.toSet()
        def powers = players.powerProfiles(canonical).collectEntries { [(it.profileId()): it.power()] }
        ids.collect { powers[aliases.getOrDefault(it, it)] }.sum()
    }

    protected Map importMatch(String admin, String teamId, Map payload, int status = 200) {
        def response = mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content(json.writeValueAsBytes(payload)))
                .andReturn().response
        assert response.status == status
        response.contentAsByteArray.length == 0 ? [:] : json.readValue(response.contentAsByteArray, Map)
    }

    protected List<String> importMembers(String admin, String teamId, List<String> names) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: names.collect { [fullName: it, phone: "+3069455500" + phoneSeq.incrementAndGet()] }])))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().response.contentAsString).get("imported")
                .toList().collect { it.get("profileId").textValue() }
    }

    protected String profileIdByName(String fullName) {
        jdbc.queryForObject("SELECT id FROM player_profiles WHERE full_name = ?", String, fullName)
    }

    protected void settleRatings(int expectedServedRows) {
        assert awaitReaction(10_000) {
            jdbc.queryForObject("SELECT count(*) FROM player_ratings WHERE projection = 'SERVED'",
                    Integer) == expectedServedRows
        }
    }

    protected String historyBody(String teamId, String viewer) {
        mvc.perform(get("/api/teams/" + teamId + "/matches/history")
                .with(JwtSupport.account(viewer)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().response.contentAsString
    }
}
