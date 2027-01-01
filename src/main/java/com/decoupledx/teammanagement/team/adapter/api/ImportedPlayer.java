package com.decoupledx.teammanagement.team.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.List;

/// One batch-imported player (FEAT-003, plan v2): `fullName` AND `phone`
/// are required — phone is the row's identity (REQ-01/REQ-15, canonical
/// `+<country code><digits>`; separators normalize on write).
public record ImportedPlayer(String fullName, String phone, LocalDate birthDate, String nationality,
        List<PreferredPosition> preferredPositions) {

    public ImportedPlayer {
        preferredPositions = preferredPositions == null ? List.of() : List.copyOf(preferredPositions);
    }
}
