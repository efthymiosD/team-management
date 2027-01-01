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

    /// Batched lookup by CANONICAL phone (import duplicate detection):
    /// hits carry profileId, fullName, accountId (claimed flag) — no PII
    /// beyond what the caller already submitted.
    List<ProfileContactDataValue> profilesByPhones(Collection<String> phones);

    boolean isPending(UUID profileId);
}
