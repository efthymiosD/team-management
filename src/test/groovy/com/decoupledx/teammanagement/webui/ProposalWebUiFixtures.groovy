package com.decoupledx.teammanagement.webui

import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.matchsides.adapter.api.MatchSidesApi
import com.decoupledx.teammanagement.matchsides.adapter.api.ProposalInfo
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Shared fixtures for the proposal-panel WEB UI specs (one cached context
 * per property set): a confirmed 10-player roster whose close captured AT
 * the fixed clock (the timely-capture window), ratings refreshed through
 * the supported read, and the proposal reached through the module API.
 * Every state change rides supported entry points; jdbc only settles or
 * seeds the RETIRED legacy-finalized state (unreachable by design).
 */
@AutoConfigureMockMvc
abstract class ProposalWebUiFixtures extends PostgresIntegrationSpec {

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @Autowired
    MatchBallotCloseJobs closeJobs

    @Autowired
    MatchSidesApi proposals

    @Autowired
    RankingRatingsApi ratings

    void cleanup() {
        truncate("player_preferred_positions", "player_profiles", "team_memberships",
                "team_invites", "teams")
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

    String myProfileIdOf(String account, String teamId) {
        def body = mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
        json.readTree(body).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }

    String createdMatchId(String adminAccount, String teamId) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/matches")
                .with(JwtSupport.account(adminAccount))
                .contentType("application/json")
                .content('{"startsAt":"2026-09-01T12:00:00Z","durationMinutes":90}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("id").textValue()
    }

    void castBallots(String teamId, String matchId, List<String> accounts) {
        accounts.each { account ->
            mvc.perform(post("/api/teams/" + teamId + "/matches/" + matchId + "/ballot")
                    .with(JwtSupport.account(account)))
                    .andExpect(status().isCreated())
        }
    }

    /** The confirmed 10-player fixture: 10 ballots, ratings current, close
     *  captured AT the fixed clock (2026-09-01T10:00:00Z) — the auto
     *  proposal lands asynchronously and the await pins it. */
    Map confirmedProposal(String adminAccount = "admin-1", List<String> members = (1..9).collect { "member-" + it }) {
        def teamId = teamIdOf(adminAccount, "FC Proposal")
        members.each { addMember(adminAccount, it, teamId) }
        def matchId = createdMatchId(adminAccount, teamId)
        castBallots(teamId, matchId, [adminAccount] + members)
        asAccount(adminAccount) { ratings.refresh() }
        jdbc.update("UPDATE matches SET voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(java.time.Instant.parse("2026-09-01T10:00:00Z"), ZoneOffset.UTC),
                UUID.fromString(matchId))
        closeJobs.runDue()
        assert awaitReaction(5000) {
            asAccount(adminAccount) { proposals.proposal(UUID.fromString(teamId), UUID.fromString(matchId)) } != null
        }
        [teamId: teamId, matchId: matchId]
    }

    /** The kicked-off + recorded variant: the match shifts past its end and
     *  the admin records a result — the proposal window closes for good. */
    Map recordedProposal() {
        def fixture = confirmedProposal()
        def teamId = UUID.fromString(fixture.teamId)
        def matchId = UUID.fromString(fixture.matchId)
        def voters = ["admin-1", "member-1", "member-2"].collect { myProfileIdOf(it, fixture.teamId) }
        jdbc.update("UPDATE matches SET starts_at = ?, voting_closes_at = ? WHERE id = ?",
                OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T18:00:00Z"), ZoneOffset.UTC),
                OffsetDateTime.ofInstant(java.time.Instant.parse("2026-08-31T17:00:00Z"), ZoneOffset.UTC),
                matchId)
        mvc.perform(post("/api/teams/" + fixture.teamId + "/matches/" + fixture.matchId + "/result")
                .with(JwtSupport.account("admin-1"))
                .contentType("application/json")
                .content('{"scoreA":3,"scoreB":1,"sideA":["' + voters[0] + '","' + voters[1] + '"],'
                        + '"sideB":["' + voters[2] + '"]}'))
                .andExpect(status().isCreated())
        [teamId: fixture.teamId, matchId: fixture.matchId]
    }

    /** The pre-retirement legacy state: FINALIZED proposals exist only from
     *  before the finalize retirement — seeded directly (disclosed). */
    void seedLegacyFinalized(String teamId, String matchId) {
        def adminProfile = myProfileIdOf("admin-1", teamId)
        jdbc.update("UPDATE assignment_proposals SET state = 'FINALIZED', "
                + "finalized_by = ?, finalized_at = now() WHERE match_id = ?",
                UUID.fromString(adminProfile), UUID.fromString(matchId))
    }

    String matchesPage(String account, String teamId) {
        mvc.perform(get("/teams/" + teamId + "/matches").with(JwtSupport.account(account)))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString
    }

    static <T> T asAccount(String actor, boolean platform = false, Closure<T> action) {
        def previous = SecurityContextHolder.context
        def context = SecurityContextHolder.createEmptyContext()
        def jwt = Jwt.withTokenValue("fixture").header("alg", "none").subject(actor).build()
        context.authentication = new JwtAuthenticationToken(jwt,
                AuthorityUtils.createAuthorityList(platform ? "ROLE_ADMIN" : "ROLE_MEMBER"))
        SecurityContextHolder.setContext(context)
        try {
            return action.call()
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }

    ProposalInfo currentProposal(String teamId, String matchId) {
        asAccount("admin-1") { proposals.proposal(UUID.fromString(teamId), UUID.fromString(matchId)) }
    }
}
