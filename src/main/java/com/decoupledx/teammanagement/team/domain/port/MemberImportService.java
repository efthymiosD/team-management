package com.decoupledx.teammanagement.team.domain.port;

import java.util.List;
import java.util.UUID;

/// The batch player import use case (FEAT-003): admin-gated INSIDE the
/// domain (ADR-0002). Phone-duplicate rows SKIP or ATTACH per the approved
/// semantics (decisions D6/D9); `confirmPhoneConflicts` carries the
/// confirmation of the interactive duplicate warning.
public interface MemberImportService {

    MemberImportOutcomeDataValue importMembers(UUID teamId,
            List<ImportedPlayerDataValue> players, boolean confirmPhoneConflicts);
}
