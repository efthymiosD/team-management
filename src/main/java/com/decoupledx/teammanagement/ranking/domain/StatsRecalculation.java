package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.StatsDerivationService;
import com.decoupledx.teammanagement.ranking.domain.port.StatsRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class StatsRecalculation implements StatsDerivationService {

    private final MatchApi matches;
    private final StatsRepository stats;
    private final PlayerProfileApi players;
    private final TransactionRunner tx;

    @Override
    public void refreshResultProjections(UUID teamId, UUID seasonId) {
        tx.run(() -> {
            stats.lockTeamProjection(teamId);
            refresh(teamId, seasonId, matches.resultsForTeam(teamId));
        });
    }

    private void refresh(UUID teamId, UUID seasonId, List<ResultInfo> results) {
        Map<UUID, StatsTotals> season = new LinkedHashMap<>();
        Map<UUID, StatsTotals> career = new LinkedHashMap<>();
        for (ResultInfo result : results) {
            Map<UUID, StatsTotals> affectedSeason = seasonId.equals(result.seasonId()) ? season : null;
            char outcome = RankingRules.outcomeOf(result.scoreA(), result.scoreB());
            boolean draw = outcome == 'D';
            scanSide(result.sideA(), draw, outcome == 'A', career, affectedSeason);
            scanSide(result.sideB(), draw, outcome == 'B', career, affectedSeason);
        }
        replaceSeason(teamId, seasonId, season);
        players.replaceTeamCareer(teamId, career.entrySet().stream()
                .map(entry -> entry.getValue().careerRow(entry.getKey())).toList());
    }

    private void replaceSeason(UUID teamId, UUID seasonId, Map<UUID, StatsTotals> season) {
        Map<UUID, Long> orders = new HashMap<>(stats.registrationOrders(teamId));
        long nextOrder = orders.values().stream().mapToLong(Long::longValue).max().orElse(0L);
        List<PlayerStatsDataValue> rows = new ArrayList<>();
        for (Map.Entry<UUID, StatsTotals> entry : season.entrySet()) {
            UUID profileId = entry.getKey();
            if (!orders.containsKey(profileId)) {
                orders.put(profileId, ++nextOrder);
            }
            rows.add(entry.getValue().seasonRow(teamId, seasonId, profileId,
                    orders.get(profileId)));
        }
        stats.replaceSeasonRows(teamId, seasonId, rows);
    }

    private void scanSide(List<ResultParticipantInfo> side, boolean draw, boolean won,
            Map<UUID, StatsTotals> career, Map<UUID, StatsTotals> season) {
        for (ResultParticipantInfo participant : side) {
            addGame(career, participant, draw, won);
            if (season != null) {
                addGame(season, participant, draw, won);
            }
        }
    }

    private void addGame(Map<UUID, StatsTotals> totals, ResultParticipantInfo participant,
            boolean draw, boolean won) {
        totals.computeIfAbsent(participant.profileId(), _ -> new StatsTotals())
                .addGame(participant.fullName(), draw, won);
    }
}
