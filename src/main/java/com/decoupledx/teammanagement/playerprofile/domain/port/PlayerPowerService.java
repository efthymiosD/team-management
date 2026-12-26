package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PlayerPowerService {

    List<PowerProfileDataValue> powerProfiles(Collection<UUID> profileIds);
}
