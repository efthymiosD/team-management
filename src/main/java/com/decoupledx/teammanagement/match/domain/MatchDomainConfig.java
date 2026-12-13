package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Domain-internal wiring; nothing here is visible to other modules (ADR-0001
 * rule 3: the only framework annotation inside the domain package).
 */
@Configuration
class MatchDomainConfig {

    @Bean
    MatchPermissionsService matchPermissions(TeamApi teams) {
        return new MatchPermissionsService(teams);
    }

    @Bean
    MatchViewsService matchViews() {
        return new MatchViewsService();
    }

    @Bean
    MatchCreationService matchCreationService(MatchPermissionsService permissions,
            MatchRepository matches, MatchViewsService views, Clock clock, TransactionRunner tx) {
        return new MatchCreationServiceImpl(permissions, matches, views, clock, tx);
    }

    @Bean
    MatchQueryService matchQueryService(MatchPermissionsService permissions,
            MatchRepository matches, MatchBallotRepository ballots, MatchViewsService views,
            Clock clock) {
        return new MatchQueryServiceImpl(permissions, matches, ballots, views, clock);
    }

    @Bean
    MatchMutations matchMutations(MatchRepository matches, MatchBallotRepository ballots,
            MatchViewsService views) {
        return new MatchMutations(matches, ballots, views);
    }

    @Bean
    MatchBallotService matchBallotService(MatchPermissionsService permissions,
            MatchMutations mutations, MatchRepository matches, MatchBallotRepository ballots,
            MatchViewsService views, Clock clock, TransactionRunner tx) {
        return new MatchBallotServiceImpl(permissions, mutations, matches, ballots, views, clock,
                tx);
    }

    @Bean
    MatchAdministrationService matchAdministrationService(MatchPermissionsService permissions,
            MatchMutations mutations, MatchRepository matches, Clock clock, TransactionRunner tx) {
        return new MatchAdministrationServiceImpl(permissions, mutations, matches, clock, tx);
    }
}
