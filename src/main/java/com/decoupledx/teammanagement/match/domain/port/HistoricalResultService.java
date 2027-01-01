package com.decoupledx.teammanagement.match.domain.port;

import java.util.List;
import java.util.UUID;

/// Trusted batch writes for completed-match imports (FEAT-003): `insert`
/// creates the dataset rows; `replaceImported` overwrites EXISTING imported
/// rows in place (row identity + season stamp preserved — an app Match row
/// is never replaced). Both run in the caller's import transaction.
public interface HistoricalResultService {

    UUID insert(UUID teamId, UUID actorId, String batchId, List<HistoricalResultDataValue> results);

    void replaceImported(UUID actorId, List<HistoricalReplacementDataValue> replacements);
}
