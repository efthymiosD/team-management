package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The ranking module's domain beans (ADR-0001: one domain config owns them).
 */
@Configuration
class RankingDomainConfig {

    @Bean
    StatsDerivationService statsDerivationService(MatchApi matches, StatsRepository stats) {
        return new StatsRecalculation(matches, stats);
    }
}
