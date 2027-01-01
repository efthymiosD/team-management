package com.decoupledx.teammanagement.match.adapter.api;

import java.util.UUID;

/// One confirmed kick-off-conflict replacement (FEAT-003, decision D12):
/// the EXISTING imported row's id and the re-resolved row content that
/// overwrites it (score, sides, guests, label). Row identity and the
/// season stamp are preserved; an app Match row is never replaced.
public record HistoricalReplacementInfo(UUID resultId, HistoricalResultInfo row) {
}
