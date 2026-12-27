package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PlayerRatingRepository {

    List<RatingProfileDataValue> findServedProfiles(Collection<UUID> profileIds);
}
