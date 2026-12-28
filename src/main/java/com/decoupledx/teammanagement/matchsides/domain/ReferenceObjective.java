package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalHistoryDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalScoreDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ReferenceObjective {

    private static final BigDecimal POWER_WEIGHT = BigDecimal.valueOf(100);
    private static final int PAIRING_WEIGHT = 10;
    private static final int POSITION_WEIGHT = 5;
    private static final int ROTATION_WEIGHT = 1;
    private static final int KEEPER_WEIGHT = 2;
    private static final int KEEPER = PreferredPosition.GK.ordinal();

    private final BigDecimal[] powers;
    private final int[][] positions;
    private final long[][] pairing;
    private final long[][] rotation;
    private final int[] counts = new int[PreferredPosition.values().length];

    ReferenceObjective(List<ProposalStrengthDataValue> players, ProposalHistoryDataValue history) {
        int size = players.size();
        powers = new BigDecimal[size];
        positions = new int[size][];
        pairing = new long[size][size];
        rotation = new long[size][2];
        Map<UUID, Integer> index = new HashMap<>();
        for (int i = 0; i < size; i++) {
            var player = players.get(i);
            index.put(player.profileId(), i);
            powers[i] = BigDecimal.valueOf(player.power());
            positions[i] = player.preferredPositions().stream().mapToInt(PreferredPosition::ordinal).toArray();
        }
        history.pairs().forEach(pair -> {
            int i = index.get(pair.first());
            int j = index.get(pair.second());
            pairing[i][j] = pair.together();
            pairing[j][i] = pair.together();
        });
        history.rotations().forEach(row -> {
            if (row.onA() == 0 && row.onB() == 0) {
                return;
            }
            int i = index.get(row.profileId());
            long difference = row.onA() - row.onB();
            rotation[i][0] = Math.abs(difference + 1);
            rotation[i][1] = Math.abs(difference - 1);
        });
    }

    ProposalScoreDataValue score(int sideA, int sideB) {
        BigDecimal power = BigDecimal.ZERO;
        long pairs = 0;
        long orientation = 0;
        Arrays.fill(counts, 0);
        for (int i = 0; i < powers.length; i++) {
            int bit = 1 << i;
            boolean a = (sideA & bit) != 0;
            if (!a && (sideB & bit) == 0) {
                continue;
            }
            power = a ? power.add(powers[i]) : power.subtract(powers[i]);
            orientation += rotation[i][a ? 0 : 1];
            for (int position : positions[i]) {
                counts[position] += a ? 1 : -1;
            }
            pairs += previousPairs(i, (a ? sideA : sideB) & (bit - 1));
        }
        int positionImbalance = positionImbalance();
        power = power.abs();
        long penalty = PAIRING_WEIGHT * pairs + POSITION_WEIGHT * positionImbalance + ROTATION_WEIGHT * orientation;
        return new ProposalScoreDataValue(power, pairs, positionImbalance, orientation, penalty,
                power.multiply(POWER_WEIGHT).add(BigDecimal.valueOf(penalty)));
    }

    private long previousPairs(int i, int peers) {
        long penalty = 0;
        while (peers != 0) {
            penalty += pairing[i][Integer.numberOfTrailingZeros(peers)];
            peers &= peers - 1;
        }
        return penalty;
    }

    private int positionImbalance() {
        int result = 0;
        for (int i = 0; i < counts.length; i++) {
            result += Math.abs(counts[i]) * (i == KEEPER ? KEEPER_WEIGHT : 1);
        }
        return result;
    }
}
