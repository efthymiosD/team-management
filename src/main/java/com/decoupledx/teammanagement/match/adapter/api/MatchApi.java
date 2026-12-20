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
     * immediately and closes at kick-off minus the creator's duration
     * preset (REQ-20, server-resolved; the KICKOFF default).
     */
    MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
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

    /**
     * Manual confirm (admin, rule 8): 200 + the post-state view; idempotent
     * (DRV-4); 409 MATCH_KICKED_OFF after kick-off.
     */
    MatchInfo confirm(UUID teamId, UUID matchId);

    /**
     * Admin size change (D11): 200 + the post-change view; 409
     * MATCH_TEAM_SIZE_BELOW_OPTINS below the opt-in count; 409
     * MATCH_KICKED_OFF after kick-off.
     */
    MatchInfo changeTeamSize(UUID teamId, UUID matchId, int requiredTeamSize);

    /** The configured kick-off slots + venue zone (the webui form enforces them). */
    KickOffSlotInfo kickOffSlots();

    /**
     * The aggregate across the viewer's CURRENT teams (plan-v5 REQ-19): the
     * optional teamIds filter is intersected with the membership (unknown or
     * foreign ids ignored) — attribution, admin flags, myBallot, the
     * needs-vote count and the hero, kick-off ascending.
     */
    MyMatchesInfo listMyMatches(List<UUID> teamIds);

    /**
     * The remaining kick-off slots for a date (REQ-22, member-gated): a bare
     * array of venue-zone HH:mm strings — today only the remaining ones,
     * past dates empty; an absent/unparseable date → 400 VALIDATION_FAILED.
     */
    List<String> remainingKickOffSlots(UUID teamId, String date);
}
