package com.decoupledx.teammanagement.match.domain;

/// The named sizes with their display-only side structure, derived from the
/// resolved preset (never stored). Unknown sizes have no side structure.
enum MatchTeamSize {

    TEN(10),
    TWELVE(12),
    FIFTEEN(15),
    EIGHTEEN(18);

    private static final String TOURNAMENT_PLACEHOLDER = "Tournament format — coming later";

    private final int players;

    MatchTeamSize(int players) {
        this.players = players;
    }

    int players() {
        return players;
    }

    String sideStructure() {
        return switch (this) {
            case TEN -> "5 v 5";
            case TWELVE -> "6 v 6";
            case FIFTEEN, EIGHTEEN -> TOURNAMENT_PLACEHOLDER;
        };
    }

    /// Null for a size outside the named presets (configurable presets).
    static MatchTeamSize from(int players) {
        for (MatchTeamSize size : values()) {
            if (size.players == players) {
                return size;
            }
        }
        return null;
    }
}
