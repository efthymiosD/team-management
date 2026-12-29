package com.decoupledx.teammanagement.matchsides

import com.decoupledx.common.error.BusinessException
import com.decoupledx.common.event.DomainEventPublisher
import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.match.adapter.api.MatchApi
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFrozen
import com.decoupledx.teammanagement.matchsides.adapter.api.MatchSidesApi
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.team.adapter.api.TeamApi
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.scheduling.config.ScheduledTaskHolder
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
    @Autowired ScheduledTaskHolder scheduler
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
        (0..<count).collectEntries { index ->
            String subject = "proposal-player-${index}"
            [(subject): join(subject)]
        }
    }

    UUID schedule(Collection<String> subjects, int size = 10, OffsetDateTime kickoff = UPCOMING,
                  String closesPreset = "KICKOFF", UUID target = teamId, String admin = CAPTAIN) {
        UUID match = asAccount(admin) {
            matches.create(target, kickoff.toInstant(), closesPreset, null, size, 60).id()
        }
        subjects.each { actor -> asAccount(actor) { matches.optIn(target, match) } }
        match
    }

    UUID confirmed(Collection<String> subjects, int size = 10) {
        UUID match = schedule(subjects, size)
        asAccount(CAPTAIN) { matches.confirm(teamId, match) }
        match
    }

    void freezeDueBallots() {
        freezeDueBallots(scheduler)
    }

    static void freezeDueBallots(ScheduledTaskHolder holder) {
        holder.scheduledTasks.find { it.task.runnable.toString().endsWith(".freezeDueBallots") }.task.runnable.run()
    }

    void redeliver(UUID match) {
        tx.run({ events.publish(new MatchBallotFrozen(teamId, match, FREEZE.toInstant())) } as Runnable)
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
