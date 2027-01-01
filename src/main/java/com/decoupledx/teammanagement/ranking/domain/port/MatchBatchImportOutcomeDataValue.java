package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

/// The batch match import outcome (FEAT-003, plan v2): `importedResults`
/// counts newly inserted rows, `replacedResults` the existing dataset rows
/// overwritten by a confirmed REPLACE; `historicalPlayers` the historical
/// profiles created by resolution. A SKIP-everything batch reports zero
/// counts and no season commitment. `batchHash` is the audit reference only.
public record MatchBatchImportOutcomeDataValue(int importedResults, int replacedResults,
        int historicalPlayers, UUID seasonId, String batchHash) {
}
