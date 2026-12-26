package com.decoupledx.teammanagement.ranking.adapter.api;

import java.util.List;
import java.util.UUID;

public record LeaderboardInfo(UUID seasonId, int seasonSequence, boolean archived, boolean archivePending,
        List<LeaderboardRowInfo> top20, List<LeaderboardRowInfo> fullList) {

    public LeaderboardInfo {
        top20 = List.copyOf(top20);
        fullList = List.copyOf(fullList);
    }
}
