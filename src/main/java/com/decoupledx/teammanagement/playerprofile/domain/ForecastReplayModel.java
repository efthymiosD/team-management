package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSideDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingUpdateDataValue;

enum ForecastReplayModel {
    NEUTRAL("neutral-0.5-v1"),
    CLASSIC("trueskill-classic-v1"),
    CONSTANT_DAMPED("trueskill-constant-085-v1"),
    GOAL_MARGIN("trueskill-goal-margin-v1");

    final String version;

    ForecastReplayModel(String version) {
        this.version = version;
    }

    RatingUpdateDataValue update(RatingCalculation engine, RatingSideDataValue a, RatingSideDataValue b,
            RatingReplayGameDataValue game) {
        return switch (this) {
            case NEUTRAL -> throw new IllegalStateException("Neutral forecast has no ratings");
            case CLASSIC -> engine.classic(a, b, game.scoreA(), game.scoreB());
            case CONSTANT_DAMPED -> engine.constantDamped(a, b, game.scoreA(), game.scoreB());
            case GOAL_MARGIN -> engine.scoreMarginWeighted(a, b, game.scoreA(), game.scoreB());
        };
    }
}
