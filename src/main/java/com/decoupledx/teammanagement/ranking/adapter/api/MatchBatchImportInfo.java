package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.UUID;

/// The batch match import outcome (FEAT-003, plan v2): `importedResults`
/// counts the newly inserted rows and `replacedResults` the existing
/// dataset rows overwritten by a confirmed REPLACE; `historicalPlayers`
/// the historical profiles the resolution created. A batch resolved SKIP-
/// everything reports zero counts and no season commitment. `batchHash`
/// is the audit reference only (identity is the kick-off, decision D12).
public record MatchBatchImportInfo(int importedResults, int replacedResults,
        int historicalPlayers, UUID seasonId, String batchHash) {
}
