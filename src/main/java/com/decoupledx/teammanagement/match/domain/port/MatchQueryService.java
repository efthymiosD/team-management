package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MyMatchesInfo;
import java.util.List;
import java.util.UUID;

/**
 * Member-facing match reads (teammates-only surfaces — the gates are inside,
 * ADR-0002): the team's matches closest kick-off first; before kick-off the
 * live opt-in state is the count, after kick-off the frozen participant
 * snapshot (D10/D-P13); the aggregate home across the viewer's current teams
 * (plan-v5 REQ-19).
 */
public interface MatchQueryService {

    List<MatchInfo> list(UUID teamId);

    MatchInfo detail(UUID teamId, UUID matchId);

    /**
     * The aggregate across the viewer's CURRENT teams (plan-v5 REQ-19): the
     * optional teamIds filter is intersected with the directory (unknown or
     * foreign ids ignored), batched, kick-off ascending, with hero + count.
     */
    MyMatchesInfo listMyMatches(List<UUID> teamIds);

    /**
     * The remaining kick-off slots for a date in the venue zone (REQ-22):
     * future dates get the full grid∩window list, today only the slots whose
     * venue-zone instant is strictly after the server clock, past dates an
     * empty list. An absent/unparseable date is a 400 VALIDATION_FAILED.
     */
    List<String> remainingSlots(UUID teamId, String date);
}
