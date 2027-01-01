package com.decoupledx.teammanagement.webui;

/// The batch match import's success state (FEAT-003, plan v2): new rows,
/// replaced duplicates (confirmed REPLACE), created historical players and
/// the stamped season text (null when nothing was written).
record MatchImportOutcome(int importedResults, int replacedResults, int historicalPlayers,
        String seasonText) {
}
