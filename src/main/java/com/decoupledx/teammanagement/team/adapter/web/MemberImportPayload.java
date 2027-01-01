package com.decoupledx.teammanagement.team.adapter.web;

import com.decoupledx.teammanagement.team.adapter.api.ImportedPlayer;
import java.util.List;

/// The batch player import payload (FEAT-003): `confirmPhoneConflicts`
/// carries the D9 confirmation of the interactive duplicate warning.
/// Row-level validation happens in the domain (friendly 400 naming the
/// row); the web layer only guards the request byte bound before parsing.
record MemberImportPayload(List<ImportedPlayer> players, boolean confirmPhoneConflicts) {
}
