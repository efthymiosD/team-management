package com.decoupledx.teammanagement.season.adapter.api;

import com.decoupledx.teammanagement.season.domain.port.SeasonDataValue;
import com.decoupledx.teammanagement.season.domain.port.SeasonLifecycleService;
import com.decoupledx.teammanagement.season.domain.port.SeasonRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class SeasonApiImpl implements SeasonApi {

    private final SeasonRepository seasons;
    private final SeasonLifecycleService lifecycle;

    @Override
    public SeasonInfo openSeasonForTeam(UUID teamId) {
        return view(seasons.openByTeam(teamId));
    }

    @Override
    public SeasonInfo lockOpenSeasonForTeam(UUID teamId) {
        return view(seasons.lockOpenByTeam(teamId));
    }

    @Override
    public SeasonEndInfo endSeason(UUID teamId) {
        return lifecycle.endSeason(teamId);
    }

    @Override
    public List<SeasonInfo> seasons(UUID teamId) {
        return lifecycle.seasons(teamId);
    }

    @Override
    public List<SeasonInfo> seasonHistory(UUID teamId) {
        return seasons.seasonsOfTeam(teamId).stream().map(this::view).toList();
    }

    @Override
    public List<UUID> closedSeasonsThrough(UUID teamId, UUID seasonId) {
        return seasons.find(seasonId)
                .filter(target -> target.teamId().equals(teamId) && target.endedAt() != null)
                .map(target -> seasons.seasonsOfTeam(teamId).stream()
                        .takeWhile(season -> season.sequence() <= target.sequence())
                        .map(SeasonDataValue::id).toList())
                .orElseGet(List::of);
    }

    private SeasonInfo view(SeasonDataValue season) {
        return new SeasonInfo(season.id(), season.teamId(), season.sequence());
    }
}
