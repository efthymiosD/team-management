package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MatchApiConfig {

    @Bean
    MatchApi matchApi(MatchCreationService matchCreation, MatchQueryService matchQuery) {
        return new MatchApiImpl(matchCreation, matchQuery);
    }
}
