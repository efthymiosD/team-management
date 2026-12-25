package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.ranking.domain.port.PlayerStatsDataValue;
import java.util.UUID;

/**
 * The recalculation's per-player accumulator (mutable holder; the persisted
 * rows are the immutable port records).
 */
final class StatsTotals {

    private String fullName;
    private int games;
    private int wins;
    private int draws;
    private int losses;
    private int points;

    StatsTotals(String fullName) {
        this.fullName = fullName;
    }

    String fullName() {
        return fullName;
    }

    void rename(String fullName) {
        this.fullName = fullName;
    }

    void addGame(boolean draw, boolean won) {
        games++;
        if (draw) {
            draws++;
        } else if (won) {
            wins++;
        } else {
            losses++;
        }
    }

    void addSeason(int games, int wins, int draws, int losses, int points) {
        this.games += games;
        this.wins += wins;
        this.draws += draws;
        this.losses += losses;
        this.points += points;
    }

    int games() {
        return games;
    }

    PlayerStatsDataValue seasonRow(UUID teamId, UUID seasonId, UUID profileId, long order) {
        return new PlayerStatsDataValue(teamId, seasonId, profileId, fullName, games, wins,
                draws, losses,
                RankingRules.WIN_POINTS * wins + RankingRules.DRAW_POINTS * draws, order, 0L);
    }}
