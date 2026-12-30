package com.decoupledx.teammanagement.match.adapter.api;

import java.util.Optional;
import java.util.UUID;

/// Committed close record and Match-owned result closure for proposal writers.
public interface MatchBallotCloseApi {

    /// The stored close record (absent while the ballot never captured).
    Optional<MatchBallotCloseInfo> closeRecord(UUID teamId, UUID matchId);

    /// Holds the match row lock through the caller's write transaction.
    boolean lockProposalWindow(UUID teamId, UUID matchId);
}
