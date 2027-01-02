package com.decoupledx.teammanagement.webui;

/// One voter in the vote-time roster: the name snapshot plus the visible
/// vote timestamp (BV-108). {@code waiting} marks voters beyond the largest
/// met preset — the same squad/queue split the close capture records.
record VoterView(ParticipantChipView player, String votedIso, String votedText, boolean waiting) {
}
