package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

public interface SeasonArchiveService {

    void archive(UUID teamId, UUID seasonId);
}
