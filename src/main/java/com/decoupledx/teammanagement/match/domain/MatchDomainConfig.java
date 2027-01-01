package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.match.adapter.config.MatchBallotProperties;
import com.decoupledx.teammanagement.match.adapter.config.MatchDurationProperties;
import com.decoupledx.teammanagement.match.adapter.config.MatchVenueProperties;
import com.decoupledx.teammanagement.match.domain.port.*;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.time.Clock;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({MatchVenueProperties.class, MatchDurationProperties.class,
        MatchBallotProperties.class})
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
    MatchBallotSettings matchBallotSettings(MatchBallotProperties ballot) {
        return new MatchBallotSettings(ballot.presets(), ballot.reservedPresets());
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
                                                  RatingFactsRepository facts, MatchBallotCloseRepository closes, MatchRepository matches,
                                                  MatchBallotSettings settings, MatchViewsService views, DomainEventPublisher events,
                                                  TransactionRunner tx, Clock clock) {
        return new ResultRecordingServiceImpl(permissions, query, seasons, results, facts, closes,
                matches, settings, views, events, tx, clock);
    }

    @Bean
    MatchHistoryService matchHistoryService(MatchPermissionsService permissions,
                                            MatchRepository matches, MatchResultRepository results,
                                            SeasonApi seasons, CurrentAccountApi accounts,
                                            PlayerProfileApi profiles,
                                            @Value("${app.features.power-score-visible}") boolean powerVisible) {
        return new MatchHistoryServiceImpl(permissions, matches, results, seasons, accounts,
                new HistoryPowerResolver(profiles), powerVisible);
    }

    @Bean
    MatchMutations matchMutations(MatchRepository matches, MatchBallotRepository ballots,
                                  MatchViewsService views) {
        return new MatchMutations(matches, ballots, views);
    }

    @Bean
    MatchBallotCloseService matchBallotCloseService(MatchRepository matches,
                                                    MatchBallotRepository ballots, MatchBallotCloseRepository closes,
                                                    MatchResultRepository results, MatchBallotSettings settings,
                                                    DomainEventPublisher events, TransactionRunner tx,
                                                    Clock clock) {
        return new MatchBallotCloseService(matches, ballots, closes, results, settings, events, tx, clock);
    }

    @Bean
    MatchBallotService matchBallotService(MatchPermissionsService permissions,                                          MatchMutations mutations, MatchRepository matches, MatchBallotRepository ballots,
                                          MatchBallotSettings settings, Clock clock, TransactionRunner tx) {
        return new MatchBallotServiceImpl(permissions, mutations, matches, ballots, settings,
                clock, tx);
    }

    @Bean
    MatchAdministrationService matchAdministrationService(MatchPermissionsService permissions,
                                                          MatchMutations mutations, MatchRepository matches, MatchBallotRepository ballots,
                                                          MatchBallotCloseRepository closes, MatchBallotSettings settings,
                                                          DomainEventPublisher events, Clock clock, TransactionRunner tx) {
        return new MatchAdministrationServiceImpl(permissions, mutations, matches, ballots, closes,
                settings, events, clock, tx);
    }
}
