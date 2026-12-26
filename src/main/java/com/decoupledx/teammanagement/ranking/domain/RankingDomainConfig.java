package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RankingDomainConfig {

    @Bean
    StatsDerivationService statsDerivationService(MatchApi matches, StatsRepository stats,
            PlayerProfileApi players, TransactionRunner tx) {
        return new StatsRecalculation(matches, stats, players, tx);
    }

    @Bean
    PlayerPerformanceService playerPerformanceService(MatchApi matches, SeasonApi seasons) {
        return new PlayerPerformanceServiceImpl(matches, seasons);
    }

}
