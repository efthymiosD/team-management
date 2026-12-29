package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.config.MatchBallotFreezeProperties;
import com.decoupledx.teammanagement.match.adapter.config.MatchDurationProperties;
import com.decoupledx.teammanagement.match.adapter.config.MatchVenueProperties;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultService;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsService;
import com.decoupledx.teammanagement.match.domain.port.ResultRecordingService;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Domain-internal wiring; nothing here is visible to other modules (ADR-0001
 * rule 3: the only framework annotation inside the domain package). The
 * venue properties bind here and feed the framework-free KickOffSlotRules.
 */
@Configuration
@EnableConfigurationProperties({MatchVenueProperties.class, MatchDurationProperties.class, MatchBallotFreezeProperties.class})
class MatchDomainConfig {

    @Bean
    KickOffSlotRules kickOffSlotRules(MatchVenueProperties venue) {
        return new KickOffSlotRules(ZoneId.of(venue.timezone()), venue.opensAt(), venue.closesAt());
    }

    @Bean
    MatchDurationRules matchDurationRules(MatchDurationProperties duration) {
        return new MatchDurationRules(duration);
    }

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
            MatchRepository matches, MatchViewsService views, Clock clock, TransactionRunner tx,
            KickOffSlotRules kickOffSlots, MatchDurationRules durationRules) {
        return new MatchCreationServiceImpl(permissions, matches, views, clock, tx, kickOffSlots,
                durationRules);
    }

    @Bean
    MatchQueryService matchQueryService(MatchPermissionsService permissions,
            MatchRepository matches, MatchBallotRepository ballots,
            MatchResultRepository results, MatchViewsService views, Clock clock,
            KickOffSlotRules kickOffSlots) {
        return new MatchQueryServiceImpl(permissions, matches, ballots, results, views, clock,
                kickOffSlots);
    }

    @Bean
    RatingFactsService ratingFactsService(RatingFactsRepository facts) {
        return new RatingFactsServiceImpl(facts);
    }

    @Bean
    HistoricalResultService historicalResultService(SeasonApi seasons, MatchResultRepository results,
            RatingFactsRepository facts, Clock clock) {
        return new HistoricalResultServiceImpl(seasons, results, facts, clock);
    }

    @Bean
    ResultRecordingService resultRecordingService(MatchPermissionsService permissions,
            MatchQueryService query, SeasonApi seasons, MatchResultRepository results,
            RatingFactsRepository facts, MatchBallotFreezeRepository freezes, MatchViewsService views,
            DomainEventPublisher events, TransactionRunner tx, Clock clock) {
        return new ResultRecordingServiceImpl(permissions, query, seasons, results, facts, freezes, views, events,
                tx, clock);
    }

    @Bean
    MatchMutations matchMutations(MatchRepository matches, MatchBallotRepository ballots,
            MatchViewsService views) {
        return new MatchMutations(matches, ballots, views);
    }

    @Bean
    MatchBallotFreezeService matchBallotFreezeService(MatchRepository matches, MatchBallotRepository ballots,
            MatchBallotFreezeRepository freezes, MatchResultRepository results, DomainEventPublisher events,
            MatchViewsService views, TransactionRunner tx, Clock clock) {
        return new MatchBallotFreezeService(matches, ballots, freezes, results, events, views, tx, clock);
    }

    @Bean
    MatchBallotService matchBallotService(MatchPermissionsService permissions,
            MatchMutations mutations, MatchRepository matches, MatchBallotRepository ballots,
            MatchViewsService views, Clock clock, TransactionRunner tx, MatchBallotFreezeProperties freeze) {
        return new MatchBallotServiceImpl(permissions, mutations, matches, ballots, views, clock,
                tx, freeze.lead());
    }

    @Bean
    MatchAdministrationService matchAdministrationService(MatchPermissionsService permissions,
            MatchMutations mutations, MatchRepository matches, Clock clock, TransactionRunner tx,
            MatchBallotFreezeProperties freeze) {
        return new MatchAdministrationServiceImpl(permissions, mutations, matches, clock, tx, freeze.lead());
    }
}
