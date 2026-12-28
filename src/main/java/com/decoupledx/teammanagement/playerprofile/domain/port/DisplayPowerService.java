package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/// Converts a rating mean to power without rounding for scoring, or to a display integer.
public interface DisplayPowerService {

    List<PowerProfileDataValue> powerProfiles(Collection<UUID> profileIds);

    double scoringPower(double mean);
}
