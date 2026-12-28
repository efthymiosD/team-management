package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalScoreDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;

final class ReferenceBalancer {

    static final String VERSION = "F-P16-v1";

    ScoredLineup choose(List<ProposalStrengthDataValue> roster, ProposalHistoryDataValue history, long seed) {
        var players = canonical(roster);
        var objective = new ReferenceObjective(players, history);
        Random random = new Random(seed);
        int n = players.size();
        int bench = n % 2 == 0 ? 0 : 1 << random.nextInt(n);
        int playing = ((1 << n) - 1) ^ bench;
        int bestA = 0;
        int tied = 0;
        ProposalScoreDataValue best = null;
        // Enumerate orientations as well as partitions; rotation can distinguish A/B.
        for (int a = playing; a != 0; a = (a - 1) & playing) {
            if (Integer.bitCount(a) != n / 2) {
                continue;
            }
            var score = objective.score(a, playing ^ a);
            int order = best == null ? -1 : score.balanceScore().compareTo(best.balanceScore());
            if (order < 0) {
                best = score;
                bestA = a;
                tied = 1;
            } else if (order == 0 && random.nextInt(++tied) == 0) {
                best = score;
                bestA = a;
            }
        }
        return new ScoredLineup(new ProposalLineupDataValue(ids(players, bestA), ids(players, playing ^ bestA),
                ids(players, bench)), best);
    }

    ProposalScoreDataValue score(List<ProposalStrengthDataValue> roster, ProposalHistoryDataValue history,
            ProposalLineupDataValue lineup) {
        var players = canonical(roster);
        return new ReferenceObjective(players, history).score(mask(players, lineup.sideA()), mask(players, lineup.sideB()));
    }

    private static List<ProposalStrengthDataValue> canonical(List<ProposalStrengthDataValue> roster) {
        return roster.stream().sorted(Comparator.comparing(ProposalStrengthDataValue::profileId)).toList();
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

    private static List<UUID> ids(List<ProposalStrengthDataValue> players, int mask) {
        List<UUID> ids = new ArrayList<>();
        while (mask != 0) {
            ids.add(players.get(Integer.numberOfTrailingZeros(mask)).profileId());
            mask &= mask - 1;
        }
        return ids;
    }
}
