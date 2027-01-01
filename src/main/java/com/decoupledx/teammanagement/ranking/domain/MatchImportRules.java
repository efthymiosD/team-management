package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchDataValue;
import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Pure batch-input rules for the match import (FEAT-003): the configured
/// game bound, the tournament rejection (decision D2 — the WHOLE batch,
/// naming the rows) and per-row field validation. Validation failure rejects
/// the WHOLE batch with a friendly 400 before any write.
final class MatchImportRules {

    static final int LABEL_MAX_LENGTH = 200;
    static final int NAME_MAX_LENGTH = 200;
    static final int BATCH_REF_MAX_LENGTH = 200;

    private MatchImportRules() {}

    static String assertBatchRef(String batchRef) {
        if (batchRef == null) {
            return null;
        }
        String ref = batchRef.strip();
        if (ref.isEmpty()) {
            return null;
        }
        if (ref.length() > BATCH_REF_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "batchId is limited to " + BATCH_REF_MAX_LENGTH + " characters");
        }
        return ref;
    }

    /// The confirmed duplicate action (decision D12): null on the first
    /// submission (the interactive warning is surfaced instead of writing);
    /// a confirmed re-submit carries REPLACE or SKIP.
    static String assertKickOffAction(String kickOffAction) {
        if (kickOffAction == null) {
            return null;
        }
        String action = kickOffAction.strip();
        if (action.isEmpty()) {
            return null;
        }
        if (!"REPLACE".equals(action) && !"SKIP".equals(action)) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "kickOffAction must be REPLACE or SKIP");
        }
        return action;
    }

    static List<MatchBatchGameDataValue> validated(MatchBatchDataValue batch, int maxGames) {
        if (batch.games().isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "The import batch is empty: at least one completed game is required");
        }
        if (batch.games().size() > maxGames) {
            throw new BusinessException(ErrorCode.IMPORT_BATCH_TOO_LARGE,
                    "The import batch exceeds the configured limit of " + maxGames + " games");
        }
        List<Integer> tournamentRows = new ArrayList<>();
        for (int i = 0; i < batch.games().size(); i++) {
            if (batch.games().get(i).tournament()) {
                tournamentRows.add(i + 1);
            }
        }
        if (!tournamentRows.isEmpty()) {
            throw new BusinessException(ErrorCode.IMPORT_TOURNAMENT_UNSUPPORTED,
                    "Tournament games cannot be imported here — rows " + tournamentRows);
        }
        List<MatchBatchGameDataValue> games = new ArrayList<>(batch.games().size());
        Set<Instant> kickOffs = new HashSet<>();
        for (int i = 0; i < batch.games().size(); i++) {
            MatchBatchGameDataValue game = normalized(i + 1, batch.games().get(i));
            assertRow(game);
            if (!kickOffs.add(OffsetDateTime.parse(game.kickOff()).toInstant())) {
                // Identity IS the kick-off (decision D12): two rows of one
                // batch cannot share it for the same team.
                throw new BusinessException(ErrorCode.IMPORT_GAME_DUPLICATE,
                        "Row " + game.row() + " repeats the kick-off of an earlier game of the same batch");
            }
            games.add(game);
        }
        return games;
    }

    private static MatchBatchGameDataValue normalized(int row, MatchBatchGameDataValue game) {
        return new MatchBatchGameDataValue(row, trimmedLabel(row, game.label()),
                game.kickOff() == null ? null : game.kickOff().strip(), game.tournament(),
                game.scoreA(), game.scoreB(), game.guestsA(), game.guestsB(),
                trimmed(game.sideA()), trimmed(game.sideB()));
    }

    private static void assertRow(MatchBatchGameDataValue game) {
        try {
            OffsetDateTime.parse(game.kickOff());
        } catch (DateTimeParseException | NullPointerException unparseable) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + game.row() + ": kickOff must be an ISO-8601 date-time with an offset");
        }
        assertRange(game.row(), "scoreA", game.scoreA());
        assertRange(game.row(), "scoreB", game.scoreB());
        assertRange(game.row(), "guestsA", game.guestsA());
        assertRange(game.row(), "guestsB", game.guestsB());
        assertSide(game.row(), "sideA", game.sideA());
        assertSide(game.row(), "sideB", game.sideB());
    }

    private static void assertRange(int row, String field, int value) {
        if (value < 0) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + row + ": " + field + " must not be negative");
        }
    }

    private static void assertSide(int row, String side, List<String> names) {
        if (names.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + row + ": " + side + " needs at least one player");
        }
        for (String name : names) {
            if (name.isEmpty()) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Row " + row + ": " + side + " carries a blank player name");
            }
            if (name.length() > NAME_MAX_LENGTH) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "Row " + row + ": " + side + " names are limited to "
                                + NAME_MAX_LENGTH + " characters");
            }
        }
    }

    private static String trimmedLabel(int row, String label) {
        if (label == null) {
            return null;
        }
        String trimmed = label.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > LABEL_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + row + ": label is limited to " + LABEL_MAX_LENGTH + " characters");
        }
        return trimmed;
    }

    private static List<String> trimmed(List<String> names) {
        return names.stream().map(name -> name == null ? "" : name.strip()).toList();
    }
}
