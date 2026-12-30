package com.decoupledx.teammanagement.match.domain;

import java.util.List;
import java.util.Optional;

/// The ballot's configured numbers (framework-free, validated at startup):
/// the ACTIVE confirm presets (a confirmed match's size always equals one of
/// them — the largest met) and the reserved presets (subs/tournament — never
/// confirmed through them). Presets must be strictly ascending and at least
/// 2 players.
public record MatchBallotSettings(List<Integer> presets, List<Integer> reservedPresets) {

    private static final int MIN_PRESET = 2;

    public MatchBallotSettings {
        presets = List.copyOf(presets);
        reservedPresets = List.copyOf(reservedPresets);
        if (presets.isEmpty()) {
            throw new IllegalArgumentException("At least one active preset is required");
        }
        validate(presets, "presets");
        validate(reservedPresets, "reservedPresets");
    }

    private static void validate(List<Integer> values, String kind) {
        int previous = 0;
        for (int value : values) {
            if (value < MIN_PRESET) {
                throw new IllegalArgumentException(
                        kind + " must be at least " + MIN_PRESET + " players");
            }
            if (value <= previous) {
                throw new IllegalArgumentException(kind + " must be strictly ascending and unique");
            }
            previous = value;
        }
    }

    /// The smallest active preset — the first voters-bar threshold.
    public int smallestPreset() {
        return presets.getFirst();
    }

    /// The largest active preset met by the given vote count.
    public Optional<Integer> largestMet(int votes) {
        for (int i = presets.size() - 1; i >= 0; i--) {
            if (votes >= presets.get(i)) {
                return Optional.of(presets.get(i));
            }
        }
        return Optional.empty();
    }

    /// True when the given size is one of the ACTIVE presets.
    public boolean isActivePreset(int size) {
        return presets.contains(size);
    }
}
