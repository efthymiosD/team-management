package com.decoupledx.teammanagement.match.domain.port;

import java.util.List;
import java.util.UUID;

public interface HistoricalResultService {
    UUID insert(UUID teamId, UUID actorId, String datasetId, List<HistoricalResultDataValue> results);
}
