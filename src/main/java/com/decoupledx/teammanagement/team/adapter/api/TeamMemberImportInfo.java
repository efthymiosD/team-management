package com.decoupledx.teammanagement.team.adapter.api;

import java.util.List;

/// The batch player import outcome (FEAT-003, decisions D6/D8): `imported`
/// holds only genuinely imported rows (new profiles and cross-team
/// attachments — attached entries carry NO claimCode), in submission order;
/// `skippedCount` reports team-scoped phone duplicates count-only.
public record TeamMemberImportInfo(int importedCount, int skippedCount,
        List<ImportedMemberInfo> imported) {

    public TeamMemberImportInfo {
        imported = List.copyOf(imported);
    }
}
