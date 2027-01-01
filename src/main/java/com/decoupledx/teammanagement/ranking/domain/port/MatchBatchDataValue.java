package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.List;

/// The submitted batch (FEAT-003): the optional client `batchRef` (the
/// audit record's note), the games, and the CONFIRMED duplicate action
/// (decision D12: "REPLACE" or "SKIP"; null = first submission, which
/// surfaces the interactive warning instead of writing).
public record MatchBatchDataValue(String batchRef, String kickOffAction,
        List<MatchBatchGameDataValue> games) {

    public MatchBatchDataValue {
        games = List.copyOf(games);
    }
}
