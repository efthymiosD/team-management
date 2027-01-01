package com.decoupledx.teammanagement.webui;

import java.util.List;

/// The batch player import's success state (FEAT-003, plan v2): counts plus
/// the claim-code rows — only rows with a raw code (new profiles) appear in
/// the share-once list; the "S skipped" feedback covers the phone duplicates.
record PlayersImportOutcome(int importedCount, int skippedCount, List<ImportedPlayerView> rows) {

    PlayersImportOutcome {
        rows = List.copyOf(rows);
    }
}
