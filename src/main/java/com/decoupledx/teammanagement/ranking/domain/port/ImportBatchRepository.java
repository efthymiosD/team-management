package com.decoupledx.teammanagement.ranking.domain.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/// The per-team import ledger (FEAT-003, plan v2): `import_batches` is an
/// AUDIT record of every submission (the content hash rides for reference
/// only — kick-off identity decides duplicates, decision D12). The kick-off
/// lookup is the duplicate guard's read half; the caller separates imported
/// rows (REPLACEable) from app Match rows (skip-only).
public interface ImportBatchRepository {

    /// Records THIS submission as the batch audit row and returns its id —
    /// the dataset id the inserted rows key on (per-submission identity).
    UUID record(UUID teamId, String batchRef, String batchHash, int gameCount);

    /// The team's rows whose kick-off instant matches any of the given ones
    /// (both imported dataset rows and app-scheduled Match rows).
    List<ImportedKickoffDataValue> existingByKickOffs(UUID teamId, Collection<Instant> kickOffs);
}
