package com.decoupledx.teammanagement.ranking.adapter.listeners;

import com.decoupledx.common.event.DomainEventListener;
import com.decoupledx.common.event.OnDomainEvent;
import com.decoupledx.teammanagement.match.adapter.api.ResultDeleted;
import com.decoupledx.teammanagement.match.adapter.api.ResultEdited;
import com.decoupledx.teammanagement.match.adapter.api.ResultRecorded;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonEnded;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class RankingResultListener implements DomainEventListener {

    private final RankingApi ranking;

    @OnDomainEvent
    public void onResultRecorded(ResultRecorded event) {
        ranking.recomputeSeasonStandings(event.teamId(), event.seasonId());
    }

    @OnDomainEvent
    public void onResultEdited(ResultEdited event) {
        ranking.recomputeSeasonStandings(event.teamId(), event.seasonId());
    }

    @OnDomainEvent
    public void onResultDeleted(ResultDeleted event) {
        ranking.recomputeSeasonStandings(event.teamId(), event.seasonId());
    }

    @OnDomainEvent
    public void onSeasonEnded(SeasonEnded event) {
    }
}
