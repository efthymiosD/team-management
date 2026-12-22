package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.util.UUID;

/**
 * Participation voting on a match (eligibility is the CURRENT roster).
 * "me"-scoped — the acting account is resolved inside (ADR-0002). Every
 * mutation serializes on the match row's locking read and re-evaluates the
 * state machine post-lock.
 */
public interface MatchBallotService {

    /** Opts the acting member in while the window is open and unconfirmed. */
    MatchInfo optIn(UUID teamId, UUID matchId);

    /**
     * Retracts the acting member's ballot while the window is open;
     * on a confirmed match the retraction de-confirms it.
     */
    void optOut(UUID teamId, UUID matchId);
}
