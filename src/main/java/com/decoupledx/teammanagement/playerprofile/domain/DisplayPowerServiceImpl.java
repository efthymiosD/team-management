package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.DisplayPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PowerProfileDataValue;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

class DisplayPowerServiceImpl implements DisplayPowerService {

    private static final int MIN_POWER = 0;
    private static final int MAX_POWER = 100;

    private final PlayerRatingService ratings;
    private final double initialMean;
    private final int defaultPower;

    DisplayPowerServiceImpl(PlayerRatingService ratings, double initialMean, int defaultPower) {
        if (defaultPower < MIN_POWER || defaultPower > MAX_POWER) {
            throw new IllegalArgumentException("app.ranking.default-power-score must be between 0 and 100");
        }
        this.ratings = ratings;
        this.initialMean = initialMean;
        this.defaultPower = defaultPower;
    }

    @Override
    public List<PowerProfileDataValue> powerProfiles(Collection<UUID> profileIds) {
        return ratings.ratingProfiles(profileIds).stream().map(row -> new PowerProfileDataValue(row.profileId(),
                displayPower(row.estimate().mean()), row.preferredPositions())).toList();
    }

    private int displayPower(double mean) {
        return (int) Math.round(scoringPower(mean));
    }

    @Override
    public double scoringPower(double mean) {
        return Math.clamp(defaultPower + 2 * (mean - initialMean), MIN_POWER, MAX_POWER);
    }
}
