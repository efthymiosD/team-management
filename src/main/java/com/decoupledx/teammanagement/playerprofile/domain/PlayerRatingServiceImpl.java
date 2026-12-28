package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerRatingService;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingEstimateDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingIdentityRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingProfileDataValue;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerRatingServiceImpl implements PlayerRatingService {

    private final PlayerRatingRepository ratings;
    private final RatingIdentityRepository identities;
    private final RatingEstimateDataValue initial;

    @Override
    public List<RatingProfileDataValue> ratingProfiles(Collection<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return List.of();
        }
        return ratings.findServedProfiles(profileIds).stream().map(this::resolve).toList();
    }

    @Override
    public Map<UUID, UUID> ratingAliases(Collection<UUID> profileIds) {
        return profileIds.isEmpty() ? Map.of() : Map.copyOf(identities.aliases(profileIds));
    }

    private RatingProfileDataValue resolve(RatingProfileDataValue row) {
        return row.estimate() != null ? row
                : new RatingProfileDataValue(row.profileId(), initial, row.preferredPositions(), null);
    }
}
