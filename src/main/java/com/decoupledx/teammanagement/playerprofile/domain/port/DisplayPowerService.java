package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/// Presentation only: derived power is never stored, fed back into a rating, or used to select sides.
public interface DisplayPowerService {

    List<PowerProfileDataValue> powerProfiles(Collection<UUID> profileIds);
}
