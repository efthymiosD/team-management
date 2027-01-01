package com.decoupledx.teammanagement.webui;

import java.util.UUID;

/// The typed score a raced result EDIT carries back (RESULT_EDIT_CONFLICT):
/// the recorded view re-renders with these values and the FRESH version on
/// reload — the typed score is never lost.
record ScoreDraft(UUID matchId, String scoreA, String scoreB) {
}
