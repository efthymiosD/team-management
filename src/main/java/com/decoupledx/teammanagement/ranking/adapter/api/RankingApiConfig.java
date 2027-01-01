package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.ranking.domain.port.GlobalRatingService;
import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardService;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchImportService;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RankingApiConfig {

    @Bean
    RankingRatingsApi rankingRatingsApi(GlobalRatingService ratings) {
        return new RankingRatingsApiImpl(ratings);
    }

    @Bean
    RankingApi rankingApi(StatsDerivationService recalc, PlayerPerformanceService performance,
            LeaderboardService leaderboard, MatchBatchImportService imports) {
        return new RankingApiImpl(recalc, performance, leaderboard, imports);
    }
}
