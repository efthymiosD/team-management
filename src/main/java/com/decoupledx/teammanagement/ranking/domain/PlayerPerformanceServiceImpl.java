package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.PlayerSeasonResultsInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.PlayerPerformanceInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.PlayerRecordInfo;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerPerformanceService;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerPerformanceServiceImpl implements PlayerPerformanceService {

    private static final PlayerRecordInfo NO_RESULTS = new PlayerRecordInfo(0, 0, 0, 0, 0);

    private final MatchApi matches;
    private final SeasonApi seasons;

    @Override
    public PlayerPerformanceInfo forMember(UUID teamId, UUID profileId) {
        var seasonList = seasons.seasons(teamId);
        var current = seasonList.isEmpty() ? null : seasonList.getLast();
        var results = matches.playerSeasonResults(teamId, profileId);
        var season = current == null ? NO_RESULTS : results.stream()
                .filter(row -> row.seasonId().equals(current.seasonId()))
                .map(row -> record(row.played(), row.wins(), row.draws()))
                .findFirst().orElse(NO_RESULTS);
        var career = record(results.stream().mapToLong(PlayerSeasonResultsInfo::played).sum(),
                results.stream().mapToLong(PlayerSeasonResultsInfo::wins).sum(),
                results.stream().mapToLong(PlayerSeasonResultsInfo::draws).sum());
        return new PlayerPerformanceInfo(current == null ? 1 : current.sequence(), season, career);
    }

    private PlayerRecordInfo record(long played, long wins, long draws) {
        return new PlayerRecordInfo(played, wins, draws, played - wins - draws,
                wins * RankingRules.WIN_POINTS + draws * RankingRules.DRAW_POINTS);
    }
}
