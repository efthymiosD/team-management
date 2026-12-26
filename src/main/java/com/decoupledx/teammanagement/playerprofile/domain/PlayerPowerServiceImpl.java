package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PowerProfileDataValue;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

class PlayerPowerServiceImpl implements PlayerPowerService {

    private static final int MIN_POWER = 0;
    private static final int MAX_POWER = 100;

    private final PlayerPowerRepository powers;
    private final int defaultPower;

    PlayerPowerServiceImpl(PlayerPowerRepository powers, int defaultPower) {
        if (defaultPower < MIN_POWER || defaultPower > MAX_POWER) {
            throw new IllegalArgumentException("app.ranking.default-power-score must be between 0 and 100");
        }
        this.powers = powers;
        this.defaultPower = defaultPower;
    }

    @Override
    public List<PowerProfileDataValue> powerProfiles(Collection<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return List.of();
        }
        return powers.findAll(profileIds).stream().map(row -> new PowerProfileDataValue(
                row.profileId(), row.power() == null ? defaultPower : row.power(),
                row.preferredPositions())).toList();
    }
}
