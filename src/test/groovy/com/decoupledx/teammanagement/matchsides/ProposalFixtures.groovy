package com.decoupledx.teammanagement.matchsides

import com.decoupledx.common.error.BusinessException
import com.decoupledx.common.event.DomainEventPublisher
import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchApi
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed
import com.decoupledx.teammanagement.match.domain.port.MatchBallotCloseJobs
import com.decoupledx.teammanagement.matchsides.adapter.api.MatchSidesApi
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.team.adapter.api.TeamApi
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import tools.jackson.databind.ObjectMapper

import java.time.OffsetDateTime

@Import(ProposalClockTestConfig)
abstract class ProposalFixtures extends PostgresIntegrationSpec {

    static final String CAPTAIN = "proposal-captain"
    static final String MEMBER = "proposal-member"
    static final String FOREIGN = "proposal-foreign"
    static final OffsetDateTime FREEZE = OffsetDateTime.parse("2026-09-01T10:00:00Z")
    static final OffsetDateTime UPCOMING = FREEZE.plusHours(1)

    @Autowired TeamApi teams
    @Autowired MatchApi matches
    @Autowired MatchSidesApi proposals
    @Autowired PlayerProfileApi profiles
    @Autowired RankingRatingsApi ratings
    @Autowired ObjectMapper json
    @Autowired ProposalTestClock clock
    @Autowired ProposalEventExecutor delivery
    @Autowired MatchBallotCloseJobs closeJobs
    @Autowired DomainEventPublisher events
    @Autowired TransactionRunner tx

    UUID teamId
    UUID captain

    void setup() {
        clock.at(FREEZE.minusDays(2))
        resetTables()
        teamId = team("Reference squad", CAPTAIN)
        captain = asAccount(CAPTAIN) { profiles.currentProfileId() }
        ratings.refresh()
    }

    void cleanup() {
        delivery.resume()
        resetTables()
    }

    private void resetTables() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    UUID team(String name, String admin) {
        asAccount(admin) { teams.create(name).teamId() }
    }

    UUID join(String subject, UUID target = teamId, String admin = CAPTAIN) {
        String token = asAccount(admin) { teams.mintInvite(target).rawToken() }
        asAccount(subject) { teams.joinByInvite(target, token).profileId() }
    }

    Map<String, UUID> roster(int count) {
        String tag = UUID.randomUUID().toString().substring(0, 8)
        (0..<count).collectEntries { index ->
            String subject = "proposal-player-${tag}-${index}"
            [(subject): join(subject)]
        }
    }

    /** count claimed members + the captain's named squad (uniqueness per test). */
    Map<String, UUID> squadOf(int count) {
        def squad = roster(count - 1)
        squad[CAPTAIN] = captain
        squad
    }

    UUID schedule(Collection<String> subjects, int size = 10, OffsetDateTime kickoff = UPCOMING,
                  String closesPreset = "ONE_HOUR", UUID target = teamId, String admin = CAPTAIN) {
        // ONE_HOUR puts the close instant AT FREEZE (kickoff − 1 h) — the
        // same cutoff/kickoff instants the freeze-era fixtures tested.
        UUID match = asAccount(admin) {
            matches.create(target, kickoff.toInstant(), closesPreset, null, 60).id()
        }
        subjects.each { actor -> asAccount(actor) { matches.optIn(target, match) } }
        match
    }

    /**
     * A CONFIRMED match fixture: the named subjects vote, fresh members fill
     * the ballot up to the ACTIVE preset (a confirmed roster always equals
     * one), then the close worker runs AT FREEZE — a SOFT_LOCKED ballot
     * auto-confirms (source AUTO) and the close capture publishes the event.
     * Callers that need the "before close" state must NOT use this.
     */
    UUID confirmed(Collection<String> subjects, int size = 10) {
        def match = schedule(subjects, size)
        (subjects.size()..<size).each { index ->
            String filler = "proposal-filler-" + UUID.randomUUID()
            join(filler)
            asAccount(filler) { matches.optIn(teamId, match) }
        }
        clock.at(FREEZE)
        closeAtFreeze()
        match
    }

    /** Runs the close worker at the current clock (the scheduler is pinned). */
    void closeAtFreeze() {
        closeJobs.runDue()
    }

    void redeliver(UUID match) {
        tx.run({ events.publish(new MatchBallotClosed(teamId, match, FREEZE.toInstant())) } as Runnable)
    }

    Map capture(UUID match) {
        json.readValue(jdbc.queryForObject("SELECT inputs::text FROM proposal_input_snapshots WHERE match_id = ?", String, match), Map)
    }

    long historyCount() {
        jdbc.queryForObject("SELECT COUNT(*) FROM assignment_history", Long)
    }

    static String rejected(Closure action) {
        try {
            action.call()
            return null
        } catch (BusinessException error) {
            return error.errorCode().name()
        }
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
}
