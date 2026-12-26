package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CareerStatsRepository {

    List<CareerStatsDataValue> findAll(UUID teamId, Collection<UUID> profileIds);

    void replace(UUID teamId, List<CareerStatsDataValue> rows);
}
