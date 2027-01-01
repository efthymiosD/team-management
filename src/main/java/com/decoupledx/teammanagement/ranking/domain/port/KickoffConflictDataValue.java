package com.decoupledx.teammanagement.ranking.domain.port;

/// One entry of the D12 kick-off-conflict warning (FEAT-003): the
/// kick-off instant (ISO-8601), the history label and the score of the
/// EXISTING imported row — existing data only, no PII.
public record KickoffConflictDataValue(String kickOff, String label, int scoreA, int scoreB) {
}
