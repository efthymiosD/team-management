package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CareerStatsService {

    List<CareerStatsDataValue> careerStats(UUID teamId, Collection<UUID> profileIds);

    void replaceTeamCareer(UUID teamId, List<CareerStatsDataValue> rows);
}
