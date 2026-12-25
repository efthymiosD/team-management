package com.decoupledx.teammanagement.ranking.domain.port;

import com.decoupledx.teammanagement.ranking.adapter.api.PlayerPerformanceInfo;

import java.util.UUID;

public interface PlayerPerformanceService {

    PlayerPerformanceInfo forMember(UUID teamId, UUID profileId);

}
