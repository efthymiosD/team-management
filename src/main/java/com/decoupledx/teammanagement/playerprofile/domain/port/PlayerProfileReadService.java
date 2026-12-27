package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PlayerProfileReadService {

    ProfileContactDataValue currentProfile();

    UUID currentProfileId();

    UUID profileIdForAccount(UUID accountId);

    ProfileContactDataValue profile(UUID profileId);

    List<ProfileContactDataValue> profilesByIds(Collection<UUID> profileIds);

    boolean isPending(UUID profileId);
}
