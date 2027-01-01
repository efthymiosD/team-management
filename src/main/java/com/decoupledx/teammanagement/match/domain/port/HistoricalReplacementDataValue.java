package com.decoupledx.teammanagement.match.domain.port;

import java.util.UUID;

/// One confirmed replacement (FEAT-003, decision D12): the existing
/// imported row's id + the re-resolved content that overwrites it.
public record HistoricalReplacementDataValue(UUID resultId, HistoricalResultDataValue row) {
}
