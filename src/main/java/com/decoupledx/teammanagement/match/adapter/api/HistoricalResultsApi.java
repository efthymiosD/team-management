package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;
import java.util.UUID;

public interface HistoricalResultsApi {

    /// Trusted batch write in the authorized import transaction. Stamps the
    /// team's OPEN season at import time (any sequence — locking read) and
    /// advances the rating source revision once, without per-result events.
    /// Rows are dataset-identity results keyed by the submission's batch id
    /// (`dataset_id`) + source row, carrying the content fingerprint for
    /// provenance reference.
    UUID insert(UUID teamId, UUID actorId, String batchId, List<HistoricalResultInfo> results);

    /// Trusted REPLACE write for confirmed kick-off conflicts (FEAT-003
    /// decision D12): overwrites the EXISTING imported rows in place —
    /// score, re-resolved sides, guests, label — preserving each row's
    /// identity and season stamp; the played time re-resolves from the row.
    /// An app Match row is never replaced.
    void replaceImported(UUID actorId, List<HistoricalReplacementInfo> replacements);
}
