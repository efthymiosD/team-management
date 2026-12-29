package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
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
     * preset (server-resolved; the KICKOFF default).
     */
    MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            int requiredTeamSize, Integer durationMinutes);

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
     * de-confirms a confirmed match.
     */
    void optOut(UUID teamId, UUID matchId);

    /**
     * Manual confirm (admin): 200 + the post-state view; idempotent
     *; 409 MATCH_KICKED_OFF after kick-off.
     */
    MatchInfo confirm(UUID teamId, UUID matchId);

    /**
     * Admin size change: 200 + the post-change view; 409
     * MATCH_TEAM_SIZE_BELOW_OPTINS below the opt-in count; 409
     * MATCH_KICKED_OFF after kick-off.
     */
    MatchInfo changeTeamSize(UUID teamId, UUID matchId, int requiredTeamSize);

    /** The configured kick-off slots + venue zone (the webui form enforces them). */
    KickOffSlotInfo kickOffSlots();

    /** The configured duration presets, ascending (the webui form's options). */
    List<Integer> durationPresets();

    /**
     * The aggregate across the viewer's CURRENT teams: the
     * optional teamIds filter is intersected with the membership (unknown or
     * foreign ids ignored) — attribution, admin flags, myBallot, the
     * needs-vote count and the hero, kick-off ascending.
     */
    MyMatchesInfo listMyMatches(List<UUID> teamIds);

    /**
     * The remaining kick-off slots for a date (member-gated): a bare
     * array of venue-zone HH:mm strings — today only the remaining ones,
     * past dates empty; an absent/unparseable date → 400 VALIDATION_FAILED.
     */
    List<String> remainingKickOffSlots(UUID teamId, String date);

    /**
     * Records actual sides and score at or after scheduled end (team admins only).
     * An admin may replace a frozen player with a teammate or anonymous guest.
     */
    default ResultInfo recordResult(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB) {
        return recordResult(teamId, matchId, scoreA, scoreB, sideA, sideB, 0, 0);
    }

    ResultInfo recordResult(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB, int guestsA, int guestsB);

    /**
     * The version-guarded score edit (team admins only): 200 + the
     * post-edit view, or 409 RESULT_EDIT_CONFLICT when the version raced.
     */
    ResultInfo editResult(UUID teamId, UUID matchId, int scoreA, int scoreB, long version);

    /** Admin-only deletion (204); the ResultDeleted event drives the reactions. */
    void deleteResult(UUID teamId, UUID matchId);

    /** One match's recorded result (members only); unknown → RESULT_NOT_FOUND. */
    ResultInfo result(UUID teamId, UUID matchId);

    /**
     * The recompute read for the standings/career reactions (and the
     * synchronous legacy import): the team's recorded results with their
     * snapshotted sides, in recorded order — ONE batched query.
     */
    List<ResultInfo> resultsForTeam(UUID teamId);

    /**
     * Internal batched proposal input. A row without a teammate carries a player's
     * Side A/B totals; a pair row counts shared sides once, independent of orientation.
     */
    List<ActualSideFrequencyInfo> actualSideHistory(UUID teamId, List<UUID> profileIds);

    /// Recorded outcomes for one player, grouped by season, for member-facing stats.
    List<PlayerSeasonResultsInfo> playerSeasonResults(UUID teamId, UUID profileId);

    /**
     * The card-display read: the recorded results for the given matches,
     * keyed by match id (ONE batched query — the matches pages show the
     * outcome without N+1).
     */
    Map<UUID, ResultInfo> resultsForMatches(List<UUID> matchIds);
}
