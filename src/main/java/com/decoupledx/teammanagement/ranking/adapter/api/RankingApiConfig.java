package com.decoupledx.teammanagement.ranking.adapter.api;

import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RankingApiConfig {

    @Bean
    RankingApi rankingApi(StatsDerivationService recalc) {
        return new RankingApiImpl(recalc);
    }
}
