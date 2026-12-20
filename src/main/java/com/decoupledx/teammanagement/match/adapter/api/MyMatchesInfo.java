package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;

/**
 * The aggregate home's view model (plan-v5 REQ-19): the viewer's current
 * teams' matches by ascending kick-off, how many still need their vote, and
 * the hero match (earliest kick-off among non-started; null when none).
 */
public record MyMatchesInfo(
        List<MatchWithTeamInfo> matches,
        int needsMyVoteCount,
        MatchWithTeamInfo nextMatch) {
}
