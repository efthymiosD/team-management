package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalLineupDataValue;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalStrengthDataValue;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.IntFunction;

final class OrientedSplits {

    private final List<ProposalStrengthDataValue> players;
    private final long seed;

    OrientedSplits(List<ProposalStrengthDataValue> canonicalPlayers, long seed) {
        this.players = canonicalPlayers;
        this.seed = seed;
    }

    static List<ProposalStrengthDataValue> canonical(List<ProposalStrengthDataValue> roster) {
        return roster.stream().sorted(Comparator.comparing(ProposalStrengthDataValue::profileId)).toList();
    }

    <T> SplitSelection<T> choose(BiFunction<Integer, Integer, T> objective, Comparator<T> comparator) {
        Random random = new Random(seed);
        int n = players.size();
        int bench = n % 2 == 0 ? 0 : 1 << random.nextInt(n);
        int playing = ((1 << n) - 1) ^ bench;
        int bestA = 0;
        int tied = 0;
        T best = null;
        // Rotation can distinguish both orientations of a partition.
        for (int a = playing; a != 0; a = (a - 1) & playing) {
            if (Integer.bitCount(a) != n / 2) {
                continue;
            }
            T score = objective.apply(a, playing ^ a);
            int order = best == null ? -1 : comparator.compare(score, best);
            if (order < 0) {
                best = score;
                bestA = a;
                tied = 1;
            } else if (order == 0 && random.nextInt(++tied) == 0) {
                best = score;
                bestA = a;
            }
        }
        return new SplitSelection<>(new ProposalLineupDataValue(
                members(bestA, this::id), members(playing ^ bestA, this::id), members(bench, this::id)), best);
    }

    static <T> List<T> members(int mask, IntFunction<T> value) {
        List<T> members = new ArrayList<>(Integer.bitCount(mask));
        while (mask != 0) {
            members.add(value.apply(Integer.numberOfTrailingZeros(mask)));
            mask &= mask - 1;
        }
        return members;
    }

    private UUID id(int index) {
        return players.get(index).profileId();
    }
}
