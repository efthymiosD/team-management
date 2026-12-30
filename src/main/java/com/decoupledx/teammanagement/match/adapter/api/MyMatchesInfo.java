package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;

public record MyMatchesInfo(
        List<MatchWithTeamInfo> matches,
        int needsMyVoteCount,
        MatchWithTeamInfo nextMatch) {
}
