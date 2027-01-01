package com.decoupledx.teammanagement.team.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.List;

/// One batch-imported player entry (FEAT-003, plan v2): `fullName` AND
/// `phone` are required — the phone arrives CANONICAL (MemberImportRules
/// normalized it: `+<country code><digits>`, no separators). `row` is the
/// 1-based position in the submitted roster, for honest validation messages.
public record ImportedPlayerDataValue(int row, String fullName, String phone, LocalDate birthDate,
        String nationality, List<PreferredPosition> preferredPositions) {

    public ImportedPlayerDataValue {
        preferredPositions = preferredPositions == null ? List.of() : List.copyOf(preferredPositions);
    }
}
