package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// Reads served TrueSkill estimates, resolving an unrated profile to the initial estimate without a write.
public interface PlayerRatingService {

    List<RatingProfileDataValue> ratingProfiles(Collection<UUID> profileIds);

    Map<UUID, UUID> ratingAliases(Collection<UUID> profileIds);
}
