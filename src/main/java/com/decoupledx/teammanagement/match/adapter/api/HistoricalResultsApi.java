package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;
import java.util.UUID;

public interface HistoricalResultsApi {

    /// Trusted batch write in the authorized import transaction. Stamps open Season 1
    /// and advances the rating source revision once, without per-result events.
    UUID insert(UUID teamId, UUID actorId, String datasetId, List<HistoricalResultInfo> results);
}
