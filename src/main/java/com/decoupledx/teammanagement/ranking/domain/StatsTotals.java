package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.playerprofile.adapter.api.CareerStatsInfo;
import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import java.util.UUID;

final class StatsTotals {

    private String fullName;
    private int games;
    private int wins;
    private int draws;
    private int losses;

    static StatsTotals withName(String name) {
        var totals = new StatsTotals();
        totals.fullName = name;
        return totals;
    }

    void addGame(String fullName, boolean draw, boolean won) {
        this.fullName = fullName;
        games++;
        if (draw) {
            draws++;
        } else if (won) {
            wins++;
        } else {
            losses++;
        }
    }

    CareerStatsInfo careerRow(UUID profileId) {
        return new CareerStatsInfo(profileId, fullName, games, wins, draws, losses, points());
    }

    private int points() {
        return RankingRules.WIN_POINTS * wins + RankingRules.DRAW_POINTS * draws;
    }

    PlayerStatsDataValue seasonRow(UUID teamId, UUID seasonId, UUID profileId, long order) {
        return new PlayerStatsDataValue(teamId, seasonId, profileId, fullName, games, wins,
                draws, losses, points(), order, 0L);
    }
}
