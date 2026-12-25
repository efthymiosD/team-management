package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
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

/**
 * The standings derivation (recompute-from-source, owner-directed): the
 * (team, season) stats rows are rebuilt from a synchronous read of match's
 * recorded results — never from deltas — so edits, deletes and event-order
 * races all converge on the truth. Registration order is allocated once
 * per (team, player) at first appearance and never reassigned. The career
 * accumulator is player profile's reaction and lives there.
 */
@RequiredArgsConstructor
class StatsRecalculation implements StatsDerivationService {

    private final MatchApi matches;
    private final StatsRepository stats;

    @Override
    public void recomputeSeasonStandings(UUID teamId, UUID seasonId) {
        recalcSeason(teamId, seasonId);
    }

    void recalcSeason(UUID teamId, UUID seasonId) {
        List<ResultInfo> teamResults = matches.resultsForTeam(teamId);
        Map<UUID, Long> orders = new HashMap<>(stats.registrationOrders(teamId));
        long nextOrder = orders.values().stream().mapToLong(Long::longValue).max().orElse(0L);
        Map<UUID, StatsTotals> byProfile = new LinkedHashMap<>();
        for (ResultInfo result : teamResults) {
            if (!seasonId.equals(result.seasonId())) {
                continue;
            }
            char outcome = RankingRules.outcomeOf(result.scoreA(), result.scoreB());
            scanSide(result.sideA(), outcome, true, byProfile);
            scanSide(result.sideB(), outcome, false, byProfile);
        }
        List<PlayerStatsDataValue> rows = new ArrayList<>();
        long[] next = {nextOrder};
        for (Map.Entry<UUID, StatsTotals> entry : byProfile.entrySet()) {
            UUID profileId = entry.getKey();
            orders.computeIfAbsent(profileId, id -> ++next[0]);
            rows.add(entry.getValue().seasonRow(teamId, seasonId, profileId,
                    orders.get(profileId)));
        }
        stats.replaceSeasonRows(seasonId, rows);
    }

    private void scanSide(List<ResultParticipantInfo> side, char outcome, boolean sideA,
            Map<UUID, StatsTotals> byProfile) {
        for (ResultParticipantInfo participant : side) {
            StatsTotals totals = byProfile.computeIfAbsent(participant.profileId(),
                    id -> new StatsTotals(participant.fullName()));
            totals.rename(participant.fullName());
            boolean draw = outcome == 'D';
            boolean won = sideA == (outcome == 'A');
            totals.addGame(draw, won);
        }
    }
}
