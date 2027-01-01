package com.decoupledx.teammanagement.team.domain.port;

import java.util.List;

/// The batch player import outcome (FEAT-003, decisions D6/D8): `imported`
/// holds ONLY genuinely imported rows (new profiles AND cross-team
/// attachments — attached entries carry no claim token), in submission
/// order; `skippedCount` reports team-scoped phone duplicates count-only
/// (no PII echo).
public record MemberImportOutcomeDataValue(List<ImportedMemberDataValue> imported, int skippedCount) {

    public MemberImportOutcomeDataValue {
        imported = List.copyOf(imported);
    }
}
