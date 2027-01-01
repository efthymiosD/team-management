package com.decoupledx.teammanagement.team.domain.port;

import java.util.List;
import java.util.UUID;

/// One member row of a successful batch import (FEAT-003, decisions D6/D8):
/// `claimToken` is the RAW code and appears EXACTLY ONCE — only on newly
/// created profiles (ADR-0003); attached/skipped rows carry none.
public record ImportedMemberDataValue(UUID profileId, String fullName, String claimToken) {

    public static List<ImportedMemberDataValue> listOf(List<ImportedMemberDataValue> entries) {
        return List.copyOf(entries);
    }
}
