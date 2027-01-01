package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.List;

/// The batch completed-match import payload (FEAT-003): `batchId` is the
/// OPTIONAL client note on the audit record; `kickOffAction` carries the
/// CONFIRMED duplicate resolution ("REPLACE"|"SKIP") on a re-submission
/// after the D12 warning (null = first submission). Row-level validation
/// happens in the domain (friendly 400 naming the row); the web layer only
/// guards the request byte bound.
public record MatchBatchImportRequest(String batchId, String kickOffAction,
        List<MatchBatchGameRequest> games) {
}
