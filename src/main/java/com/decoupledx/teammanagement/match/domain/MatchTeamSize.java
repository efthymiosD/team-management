package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;

/**
 * The predefined side options (owner rule 1): a required team size is one of
 * {10, 12, 15, 18} — never a magic int. The side structure is display-only
 * (D-P12): derived here, never stored.
 */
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

    static MatchTeamSize of(int players) {
        for (MatchTeamSize size : values()) {
            if (size.players == players) {
                return size;
            }
        }
        throw new BusinessException(ErrorCode.MATCH_TEAM_SIZE_INVALID);
    }
}
