package com.decoupledx.teammanagement.webui;

/// One entry of the D12 kick-off-conflict warning (FEAT-003): the kick-off,
/// the history label and the score of the EXISTING imported row.
record KickoffConflictView(String kickOff, String label, String score) {
}
