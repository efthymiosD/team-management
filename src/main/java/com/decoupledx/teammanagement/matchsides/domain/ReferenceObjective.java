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
        for (int i = 0; i < powers.length; i++) {
            int bit = 1 << i;
            if ((sideA & bit) != 0) {
                power = power.add(powers[i]);
            } else if ((sideB & bit) != 0) {
                power = power.subtract(powers[i]);
            }
        }
        power = power.abs();
        var components = components(sideA, sideB);
        int positionImbalance = KEEPER_WEIGHT * components.keepers() + components.otherPositions();
        long penalty = PAIRING_WEIGHT * components.pairing() + POSITION_WEIGHT * positionImbalance
                + ROTATION_WEIGHT * components.rotation();
        return new ProposalScoreDataValue(power, components.pairing(), positionImbalance, components.rotation(), penalty,
                power.multiply(POWER_WEIGHT).add(BigDecimal.valueOf(penalty)));
    }

    SplitComponents components(int sideA, int sideB) {
        long pairs = 0;
        long orientation = 0;
        Arrays.fill(counts, 0);
        for (int i = 0; i < powers.length; i++) {
            int bit = 1 << i;
            boolean a = (sideA & bit) != 0;
            if (!a && (sideB & bit) == 0) {
                continue;
            }
            orientation += rotation[i][a ? 0 : 1];
            for (int position : positions[i]) {
                counts[position] += a ? 1 : -1;
            }
            pairs += previousPairs(i, (a ? sideA : sideB) & (bit - 1));
        }
        int keepers = Math.abs(counts[KEEPER]);
        return new SplitComponents(keepers, Arrays.stream(counts).map(Math::abs).sum() - keepers, pairs, orientation);
    }

    private long previousPairs(int i, int peers) {
        long penalty = 0;
        while (peers != 0) {
            penalty += pairing[i][Integer.numberOfTrailingZeros(peers)];
            peers &= peers - 1;
        }
        return penalty;
    }

}
