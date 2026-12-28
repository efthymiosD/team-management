package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.HistoricalProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class HistoricalProfileServiceImpl implements HistoricalProfileService {

    private final PlayerProfileRepository profiles;
    private final Clock clock;

    @Override
    public List<UUID> create(List<String> names) {
        Instant now = clock.instant();
        var historical = names.stream().map(name -> PlayerProfile.historical(name, now).toData()).toList();
        profiles.insertHistorical(historical);
        return historical.stream().map(PlayerProfileDataValue::id).toList();
    }
}
