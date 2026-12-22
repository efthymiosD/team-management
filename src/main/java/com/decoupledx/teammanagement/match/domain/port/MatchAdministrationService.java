package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.util.UUID;

/**
 * The team-admin match lifecycle use cases (rules 4/7/8). "me"-scoped,
 * admin-gated INSIDE the domain (ADR-0002); every mutation serializes on the
 * match row's locking read and re-evaluates the state machine post-lock
 *, so the returned view is always the post-change state.
 */
public interface MatchAdministrationService {

    /**
     * Manual confirm: until kick-off, below the required size, also on a
     * past-close unconfirmed match; IDEMPOTENT on an already-confirmed
     * match (never a 409, never a re-stamp).
     */
    MatchInfo confirm(UUID teamId, UUID matchId);

    /**
     * The admin size change: allowed iff optIns ≤ newSize (lower bound →
     * 409 MATCH_TEAM_SIZE_BELOW_OPTINS, state untouched); the unified
     * outcome — confirmed iff optIns ≥ newSize (any window state), otherwise
     * voting reopens, window OPEN only (a past-close frozen state is never
     * undone).
     */
    MatchInfo changeTeamSize(UUID teamId, UUID matchId, int requiredTeamSize);
}
