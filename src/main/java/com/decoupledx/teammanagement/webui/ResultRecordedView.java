package com.decoupledx.teammanagement.webui;

/// The recorded-result presentation (approved mockup §2.4): the score, the
/// actual squads with guests as counts, the season stamp + version for the
/// score-only version-guarded edit, and the two-step deletion. The edit's
/// raced conflict keeps the typed score via the separate flash draft.
record ResultRecordedView(
        int scoreA,
        int scoreB,
        String sideAText,
        String sideBText,
        String metaText,
        long version) {
}
