package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.identity.adapter.api.CurrentAccountApi;
import com.decoupledx.teammanagement.match.adapter.api.HistoricalResultsApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingReplayApi;
import com.decoupledx.teammanagement.ranking.adapter.config.MatchImportProperties;
import com.decoupledx.teammanagement.ranking.domain.port.GlobalRatingService;
import com.decoupledx.teammanagement.ranking.domain.port.ImportBatchRepository;
import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardService;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchImportService;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveRepository;
import com.decoupledx.teammanagement.ranking.domain.port.SeasonArchiveService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MatchImportProperties.class)
class RankingDomainConfig {

    @Bean
    MatchBatchImportService matchBatchImportService(TeamApi teams, ImportBatchRepository batches,
            MatchRatingFactsApi facts, HistoricalResultsApi historical, PlayerProfileApi profiles,
            StatsDerivationService standings, GlobalRatingService ratings,
            RegistrationOrderService registration, MatchImportProperties limits, TransactionRunner tx) {
        return new MatchBatchImportServiceImpl(teams, batches, facts, historical,
                new MatchNameResolutionService(profiles), standings, ratings, registration,
                limits.maxGames(), tx);
    }

    @Bean
    GlobalRatingService globalRatingService(MatchRatingFactsApi facts, RatingReplayApi replay,
            PlayerProfileApi profiles, TransactionRunner tx) {
        return new GlobalRatingServiceImpl(facts, replay, profiles, tx);
    }

    @Bean
    StatsDerivationService statsDerivationService(MatchApi matches, StatsRepository stats,
            PlayerProfileApi players, RegistrationOrderService registration, TransactionRunner tx) {
        return new StatsRecalculationService(matches, stats, players, registration, tx);
    }

    @Bean
    RegistrationOrderService registrationOrderService(StatsRepository stats) {
        return new RegistrationOrderService(stats);
    }

    @Bean
    LeaderboardService leaderboardService(TeamApi teams, SeasonApi seasons, PlayerProfileApi players,
            StatsRepository stats, SeasonArchiveRepository archives, TransactionRunner tx,
            CurrentAccountApi accounts,
            @Value("${app.features.power-score-visible}") boolean powerVisible) {
        return new LeaderboardServiceImpl(teams, seasons, players, stats, archives, tx, accounts, powerVisible);
    }

    @Bean
    SeasonArchiveService seasonArchiveService(SeasonApi seasons, MatchApi matches, TeamApi teams,
            PlayerProfileApi players, StatsRepository stats, RegistrationOrderService registration,
            SeasonArchiveRepository archives, TransactionRunner tx) {
        return new SeasonArchiveServiceImpl(seasons, matches, teams, players, stats, registration, archives, tx);
    }

    @Bean
    PlayerPerformanceService playerPerformanceService(MatchApi matches, SeasonApi seasons) {
        return new PlayerPerformanceServiceImpl(matches, seasons);
    }

}
