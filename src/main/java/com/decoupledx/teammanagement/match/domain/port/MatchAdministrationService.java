package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.util.UUID;

/**
 * The team-admin match lifecycle use cases (rules 4/7/8). "me"-scoped,
 * admin-gated INSIDE the domain (ADR-0002); every mutation serializes on the
 * match row's locking read and re-evaluates the state machine post-lock
 * (D-P02), so the returned view is always the post-change state.
 */
public interface MatchAdministrationService {

    /**
     * Manual confirm (rule 8): until kick-off, below the required size, also
     * on a past-close unconfirmed match (D13); IDEMPOTENT on an
     * already-confirmed match (DRV-4 — never a 409, never a re-stamp).
     */
    MatchInfo confirm(UUID teamId, UUID matchId);

    /**
     * The admin size change (D11): allowed iff optIns ≤ newSize (lower bound
     * → 409 MATCH_TEAM_SIZE_BELOW_OPTINS, state untouched); the unified
     * rule-7 outcome — confirmed iff optIns ≥ newSize (any window state,
     * DRV-7), otherwise voting reopens, window OPEN only (DRV-5; a past-close
     * frozen state is never undone, DRV-2).
     */
    MatchInfo changeTeamSize(UUID teamId, UUID matchId, int requiredTeamSize);
}
