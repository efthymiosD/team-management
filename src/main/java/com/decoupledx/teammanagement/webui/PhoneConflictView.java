package com.decoupledx.teammanagement.webui;

/// One entry of the D9 phone-conflict warning (FEAT-003): the normalized
/// phone, the other team's name and the claimed flag — the server-resolved
/// duplicates payload, rendered by the warning state.
record PhoneConflictView(String phone, String teamName, boolean claimed) {
}
