package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.CareerStatsInfo;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ResultStatistics {

    private final Map<UUID, StatsTotals> season = new LinkedHashMap<>();
    private final Map<UUID, StatsTotals> career = new LinkedHashMap<>();

    ResultStatistics(UUID seasonId, List<ResultInfo> results) {
        for (ResultInfo result : results) {
            boolean inSeason = seasonId.equals(result.seasonId());
            char outcome = RankingRules.outcomeOf(result.scoreA(), result.scoreB());
            scanSide(result.sideA(), outcome == 'D', outcome == 'A', inSeason);
            scanSide(result.sideB(), outcome == 'D', outcome == 'B', inSeason);
        }
    }

    Collection<UUID> profilesInResultOrder() {
        return career.keySet();
    }

    List<CareerStatsInfo> careerRows() {
        return career.entrySet().stream()
                .map(entry -> entry.getValue().careerRow(entry.getKey())).toList();
    }

    List<PlayerStatsDataValue> seasonRows(UUID teamId, UUID seasonId, Map<UUID, Long> orders) {
        return season.entrySet().stream()
                .map(entry -> entry.getValue().seasonRow(teamId, seasonId, entry.getKey(),
                        orders.get(entry.getKey())))
                .toList();
    }

    private void scanSide(List<ResultParticipantInfo> side, boolean draw, boolean won, boolean inSeason) {
        for (ResultParticipantInfo player : side) {
            career.computeIfAbsent(player.profileId(), _ -> new StatsTotals())
                    .addGame(player.fullName(), draw, won);
            if (inSeason) {
                season.computeIfAbsent(player.profileId(), _ -> new StatsTotals())
                        .addGame(player.fullName(), draw, won);
            }
        }
    }
}
