package com.decoupledx.teammanagement.webui;

import java.util.UUID;

/// One season-selector option: live season first, then the archived ones —
/// the label is prebuilt translated text ("Season N (live)" / "Season N").
record LeaderboardSeasonOptionView(UUID seasonId, String label, boolean selected) {
}
