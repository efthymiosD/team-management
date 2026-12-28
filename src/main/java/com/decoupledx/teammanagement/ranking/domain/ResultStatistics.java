package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.CareerStatsInfo;
import com.decoupledx.teammanagement.ranking.domain.port.HistoricalRegistrationDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class ResultStatistics {

    private final Map<UUID, StatsTotals> season = new LinkedHashMap<>();
    private final Map<UUID, StatsTotals> career = new LinkedHashMap<>();

    ResultStatistics(UUID seasonId, List<ResultInfo> results, List<HistoricalRegistrationDataValue> historical) {
        Map<UUID, Set<UUID>> workbookRoster = new HashMap<>();
        for (var row : historical) {
            workbookRoster.computeIfAbsent(row.seasonId(), _ -> new HashSet<>()).add(row.profileId());
            career.put(row.profileId(), StatsTotals.withName(row.fullName()));
            if (seasonId.equals(row.seasonId())) {
                season.put(row.profileId(), StatsTotals.withName(row.fullName()));
            }
        }
        for (ResultInfo result : results) {
            boolean inSeason = seasonId.equals(result.seasonId());
            char outcome = RankingRules.outcomeOf(result.scoreA(), result.scoreB());
            Set<UUID> eligible = result.matchId() == null ? workbookRoster.get(result.seasonId()) : null;
            scanSide(result.sideA(), outcome == 'D', outcome == 'A', inSeason, eligible);
            scanSide(result.sideB(), outcome == 'D', outcome == 'B', inSeason, eligible);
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

    private void scanSide(List<ResultParticipantInfo> side, boolean draw, boolean won, boolean inSeason,
            Set<UUID> eligible) {
        for (ResultParticipantInfo player : side) {
            if (eligible != null && !eligible.contains(player.profileId())) {
                continue;
            }
            career.computeIfAbsent(player.profileId(), _ -> new StatsTotals())
                    .addGame(player.fullName(), draw, won);
            if (inSeason) {
                season.computeIfAbsent(player.profileId(), _ -> new StatsTotals())
                        .addGame(player.fullName(), draw, won);
            }
        }
    }
}
