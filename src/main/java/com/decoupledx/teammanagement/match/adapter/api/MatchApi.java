package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Facade over the match module's use-case and query ports — the bean other
 * modules (incl. the webui) use for this module. All mutating methods are
 * "me"-scoped or admin-gated INSIDE the domain (ADR-0002); the reads are
 * member-gated (teammates-only).
 */
public interface MatchApi {

    /**
     * Announces a match for a team (team admins only): voting opens
     * immediately and closes at the admin's override (≤ start) or at the
     * match start (D12 default).
     */
    MatchInfo create(UUID teamId, Instant startsAt, Instant closesAt, String label,
            int requiredTeamSize);

    /** The team's matches (members only), closest kick-off first. */
    List<MatchInfo> list(UUID teamId);

    /** One match's full view (members only); unknown id → MATCH_NOT_FOUND. */
    MatchInfo detail(UUID teamId, UUID matchId);

    /**
     * Opts the acting member in while voting is open (201 + the
     * post-mutation view); a duplicate ballot is a 409.
     */
    MatchInfo optIn(UUID teamId, UUID matchId);

    /**
     * Retracts the acting member's ballot (204) while the window is open;
     * de-confirms a confirmed match (D7).
     */
    void optOut(UUID teamId, UUID matchId);
}
