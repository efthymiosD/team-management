package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

public interface RatingIdentityRepository {

    long lockRevision();

    void addAlias(UUID pendingId, UUID canonicalId);

    Map<UUID, UUID> aliases(Collection<UUID> profileIds);
}
