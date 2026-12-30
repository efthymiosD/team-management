package com.decoupledx.teammanagement.match.adapter.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface MatchApi {

    /// Announces a match for a team (team admins only): voting opens
    /// immediately and closes at kick-off minus the creator's close preset
    /// (server-resolved; the KICKOFF default). NO size input — a confirmed
    /// match's size always resolves from the ballot presets.
    MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            Integer durationMinutes);

    /// The team's matches (members only), closest kick-off first.
    List<MatchInfo> list(UUID teamId);

    /// One match's full view (members only); unknown id → MATCH\_NOT\_FOUND.
    MatchInfo detail(UUID teamId, UUID matchId);

    /// Opts the acting member in while voting is open (201 + the
    /// post-mutation view); a duplicate ballot is a 409.
    MatchInfo optIn(UUID teamId, UUID matchId);

    /// Retracts the acting member's ballot (204) while the window is open;
    /// a withdrawal that makes the ballot uneven returns it to OPEN.
    void optOut(UUID teamId, UUID matchId);

    /// Manual confirm (admin): pre-close requires a SOFT\_LOCKED ballot and
    /// closes it early; after the close time the payload's additional
    /// members (non-voting teammates) and guests fill the captured roster
    /// up to exactly one active preset. 200 + the post-state view.
    MatchInfo confirm(UUID teamId, UUID matchId, List<UUID> additionalMembers, Integer guests);

    /// Admin cancel before start (DRAFT or CONFIRMED): the match becomes
    /// CANCELLED and the ballot CLOSED immediately.
    MatchInfo cancel(UUID teamId, UUID matchId);

    /// Admin roster replacement on a CONFIRMED match: the out member leaves
    /// the captured roster for a teammate (pending included) or one guest;
    /// match and ballot states stay unchanged and the close event is
    /// re-published (the proposal retrigger).
    MatchInfo replaceRosterMember(UUID teamId, UUID matchId, UUID outProfileId, UUID inProfileId);

    /// The configured kick-off slots + venue zone (the webui form enforces them).
    KickOffSlotInfo kickOffSlots();

    /// The active ballot presets, ascending (the voters bar's thresholds).
    List<Integer> ballotPresets();

    /// The reserved ballot presets, ascending (coming-soon formats).
    List<Integer> reservedBallotPresets();

    /// The configured duration presets, ascending (the webui form's options).
    List<Integer> durationPresets();

    /// The aggregate across the viewer's CURRENT teams: the
    /// optional teamIds filter is intersected with the membership (unknown or
    /// foreign ids ignored) — attribution, admin flags, myBallot, the
    /// needs-vote count and the hero, kick-off ascending.
    MyMatchesInfo listMyMatches(List<UUID> teamIds);

    /// The remaining kick-off slots for a date (member-gated): a bare
    /// array of venue-zone HH:mm strings — today only the remaining ones,
    /// past dates empty; an absent/unparseable date → 400 VALIDATION\_FAILED.
    List<String> remainingKickOffSlots(UUID teamId, String date);

    /// Records actual sides and score at or after scheduled end (team admins only).
    /// An admin may replace a frozen player with a teammate or anonymous guest.
    default ResultInfo recordResult(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB) {
        return recordResult(teamId, matchId, scoreA, scoreB, sideA, sideB, 0, 0);
    }

    ResultInfo recordResult(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB, int guestsA, int guestsB);

    /// The version-guarded score edit (team admins only): 200 + the
    /// post-edit view, or 409 RESULT\_EDIT\_CONFLICT when the version raced.
    ResultInfo editResult(UUID teamId, UUID matchId, int scoreA, int scoreB, long version);

    /// Admin-only deletion (204); the ResultDeleted event drives the reactions.
    void deleteResult(UUID teamId, UUID matchId);

    /// One match's recorded result (members only); unknown → RESULT\_NOT\_FOUND.
    ResultInfo result(UUID teamId, UUID matchId);

    /// The recompute read for the standings/career reactions (and the
    /// synchronous legacy import): the team's recorded results with their
    /// snapshotted sides, in recorded order — ONE batched query.
    List<ResultInfo> resultsForTeam(UUID teamId);

    /// Internal batched proposal input. A row without a teammate carries a player's
    /// Side A/B totals; a pair row counts shared sides once, independent of orientation.
    List<ActualSideFrequencyInfo> actualSideHistory(UUID teamId, List<UUID> profileIds);

    /// Recorded outcomes for one player, grouped by season, for member-facing stats.
    List<PlayerSeasonResultsInfo> playerSeasonResults(UUID teamId, UUID profileId);

    /// The card-display read: the recorded results for the given matches,
    /// keyed by match id (ONE batched query — the matches pages show the
    /// outcome without N+1).
    Map<UUID, ResultInfo> resultsForMatches(List<UUID> matchIds);
}
