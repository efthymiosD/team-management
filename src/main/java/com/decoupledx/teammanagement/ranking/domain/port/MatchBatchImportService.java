package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

/// The batch completed-match import use case (FEAT-003): admin-gated INSIDE
/// the domain (ADR-0002). ALL-OR-NOTHING — one transaction writes every
/// inserted dataset result (and overwrites confirmed REPLACE rows), or
/// surfaces the interactive duplicate warning. Kick-off instant identity
/// (decision D12) decides duplicates; the use case is named for what it
/// imports: historical completed matches.
public interface MatchBatchImportService {

    MatchBatchImportOutcomeDataValue importHistoricalMatches(UUID teamId, MatchBatchDataValue batch);
}
