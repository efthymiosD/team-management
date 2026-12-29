package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MyMatchesInfo;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Member-facing match reads (teammates-only surfaces — the gates are inside,
 * ADR-0002): the team's matches closest kick-off first; before kick-off the
 * live opt-in state is the count, after kick-off the frozen participant
 * snapshot; the aggregate home across the viewer's current teams.
 */
public interface MatchQueryService {

    List<MatchInfo> list(UUID teamId);

    MatchInfo detail(UUID teamId, UUID matchId);

    /**
     * The recompute read behind {@code MatchApi.resultsForTeam}: the
     * team's recorded results with their sides, in recorded order.
     */
    List<MatchResultDataValue> resultsForTeam(UUID teamId);

    List<ActualSideFrequencyDataValue> actualSideHistory(UUID teamId, List<UUID> profileIds);

    List<PlayerSeasonResultsDataValue> playerSeasonResults(UUID teamId, UUID profileId);

    /**
     * The card-display read: the recorded results for the given matches,
     * keyed by match id (ONE batched query — the matches pages show the
     * outcome without N+1).
     */
    Map<UUID, MatchResultDataValue> resultsForMatches(Collection<UUID> matchIds);

    /**
     * The aggregate across the viewer's CURRENT teams: the
     * optional teamIds filter is intersected with the directory (unknown or
     * foreign ids ignored), batched, kick-off ascending, with hero + count.
     */
    MyMatchesInfo listMyMatches(List<UUID> teamIds);

    /**
     * The remaining kick-off slots for a date in the venue zone:
     * future dates get the full grid∩window list, today only the slots whose
     * venue-zone instant is strictly after the server clock, past dates an
     * empty list. An absent/unparseable date is a 400 VALIDATION_FAILED.
     */
    List<String> remainingSlots(UUID teamId, String date);
}
