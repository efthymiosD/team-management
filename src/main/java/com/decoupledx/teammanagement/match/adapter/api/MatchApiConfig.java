package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.domain.KickOffSlotRules;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MatchApiConfig {

    @Bean
    MatchApi matchApi(MatchCreationService matchCreation, MatchQueryService matchQuery,
            MatchBallotService matchBallots, MatchAdministrationService matchAdministration,
            KickOffSlotRules kickOffSlots) {
        return new MatchApiImpl(matchCreation, matchQuery, matchBallots, matchAdministration,
                kickOffSlots);
    }
}
