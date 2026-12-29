package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalScoreDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

final class ReferenceBalancer {

    static final String VERSION = "F-P16-v1";

    ScoredLineup choose(List<ProposalStrengthDataValue> roster, ProposalHistoryDataValue history, long seed) {
        var players = OrientedSplits.canonical(roster);
        var objective = new ReferenceObjective(players, history);
        var selected = new OrientedSplits(players, seed).choose(objective::score,
                Comparator.comparing(ProposalScoreDataValue::balanceScore));
        return new ScoredLineup(selected.lineup(), selected.score());
    }

    ProposalScoreDataValue score(List<ProposalStrengthDataValue> roster, ProposalHistoryDataValue history,
            ProposalLineupDataValue lineup) {
        var players = OrientedSplits.canonical(roster);
        return new ReferenceObjective(players, history).score(mask(players, lineup.sideA()), mask(players, lineup.sideB()));
    }

    private static int mask(List<ProposalStrengthDataValue> players, List<UUID> side) {
        int mask = 0;
        for (int i = 0; i < players.size(); i++) {
            if (side.contains(players.get(i).profileId())) {
                mask |= 1 << i;
            }
        }
        return mask;
    }

}
