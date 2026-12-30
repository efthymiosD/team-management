package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.adapter.config.MatchVenueProperties;
import com.decoupledx.teammanagement.match.domain.KickOffSlotRules;
import com.decoupledx.teammanagement.match.domain.MatchBallotSettings;
import com.decoupledx.teammanagement.match.domain.MatchDurationRules;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultService;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchHistoryService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsService;
import com.decoupledx.teammanagement.match.domain.port.ResultRecordingService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class MatchApiConfig {

    @Bean
    HistoricalResultsApi historicalResultsApi(HistoricalResultService imports) {
        return new HistoricalResultsApiImpl(imports);
    }

    @Bean
    MatchRatingFactsApi matchRatingFactsApi(RatingFactsService facts) {
        return new MatchRatingFactsApiImpl(facts);
    }

    @Bean
    MatchHistoryApi matchHistoryApi(MatchHistoryService history) {
        return history::history;
    }

    @Bean
    MatchApi matchApi(MatchCreationService matchCreation, MatchQueryService matchQuery,
            MatchBallotService matchBallots, MatchAdministrationService matchAdministration,
            KickOffSlotRules kickOffSlots, MatchDurationRules durationRules,
            MatchVenueProperties venue, ResultRecordingService results,
            MatchBallotSettings ballotSettings) {
        return new MatchApiImpl(matchCreation, matchQuery, matchBallots, matchAdministration,
                kickOffSlots, durationRules, venue, results, ballotSettings);
    }
}
