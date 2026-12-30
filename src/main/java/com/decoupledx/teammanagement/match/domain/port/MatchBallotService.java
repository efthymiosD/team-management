package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.util.UUID;

/// Participation voting on a match (eligibility is the CURRENT roster).
/// "me"-scoped — the acting account is resolved inside (ADR-0002). Every
/// mutation serializes on the match row's locking read and re-evaluates the
/// state machine post-lock.
public interface MatchBallotService {

    /// Opts the acting member in while the window is open and unconfirmed.
    MatchInfo optIn(UUID teamId, UUID matchId);

    /// Retracts the acting member's ballot while the window is open; a
    /// withdrawal that makes the ballot uneven returns it to OPEN (a
    /// confirmed match's ballot is CLOSED — never de-confirmed by opt-out).
    void optOut(UUID teamId, UUID matchId);
}
