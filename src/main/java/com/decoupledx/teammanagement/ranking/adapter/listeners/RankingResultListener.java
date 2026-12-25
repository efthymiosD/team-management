package com.decoupledx.teammanagement.ranking.adapter.listeners;

import com.decoupledx.common.event.DomainEventListener;
import com.decoupledx.common.event.OnDomainEvent;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingApi;
import com.decoupledx.teammanagement.shared.event.ResultDeleted;
import com.decoupledx.teammanagement.shared.event.ResultEdited;
import com.decoupledx.teammanagement.shared.event.ResultRecorded;
import com.decoupledx.teammanagement.shared.event.SeasonEnded;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The ranking module's event reactions: each Result* event routes a
 * recompute of that (team, season) standings from source — immune to
 * event-ordering races (Deleted after Edited recomputes to the truth) and
 * replay-safe (registry redelivery recomputes unchanged). Reads may lag by
 * the async processing window (the recorded consequence of the
 * event-driven derivation). SeasonEnded materializes the archive rows
 * (recomputed from source at reaction time).
 */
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
        // parked — the archive materialization (recomputed season_ranking_rows)
        // lands with the leaderboard/archives subtask
    }
}
