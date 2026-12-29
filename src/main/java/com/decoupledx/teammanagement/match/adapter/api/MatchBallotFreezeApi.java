package com.decoupledx.teammanagement.match.adapter.api;

import java.util.Optional;
import java.util.UUID;

/** Committed roster and Match-owned result closure for proposal writers. */
public interface MatchBallotFreezeApi {

    Optional<MatchBallotFreezeInfo> frozenRoster(UUID teamId, UUID matchId);

    /** Holds the match row lock through the caller's write transaction. */
    boolean lockProposalWindow(UUID teamId, UUID matchId);
}
