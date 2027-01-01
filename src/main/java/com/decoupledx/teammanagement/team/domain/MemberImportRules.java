package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.shared.PhoneNumbers;
import com.decoupledx.teammanagement.team.domain.port.ImportedPlayerDataValue;
import java.util.List;

/// Pure batch-input rules for the player import (FEAT-003): the configured
/// roster bound and per-entry validation — name AND phone are required,
/// the phone canonical (REQ-15: country code required, separators stripped,
/// `00` → `+`). Validation failure rejects the WHOLE batch with a friendly
/// 400 naming the row before any write.
final class MemberImportRules {

    private MemberImportRules() {}

    static List<ImportedPlayerDataValue> assertBatch(List<ImportedPlayerDataValue> players, int maxPlayers) {
        if (players == null || players.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "The import batch is empty: at least one player is required");
        }
        if (players.size() > maxPlayers) {
            throw new BusinessException(ErrorCode.IMPORT_BATCH_TOO_LARGE,
                    "The import batch exceeds the configured limit of " + maxPlayers + " players");
        }
        return players.stream().map(MemberImportRules::normalize).toList();
    }

    private static ImportedPlayerDataValue normalize(ImportedPlayerDataValue player) {
        String name = player.fullName() == null ? "" : player.fullName().strip();
        if (name.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + player.row() + ": fullName is required");
        }
        String phone;
        try {
            phone = PhoneNumbers.normalize(player.phone());
        } catch (IllegalArgumentException missingCountryCode) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + player.row() + ": phone must include a country code, e.g. +306945550001");
        }
        if (phone == null) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "Row " + player.row() + ": phone is required");
        }
        return new ImportedPlayerDataValue(player.row(), name, phone, player.birthDate(),
                player.nationality(), player.preferredPositions());
    }
}
