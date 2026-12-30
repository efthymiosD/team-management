package com.decoupledx.teammanagement.webui;

import java.util.Map;
import java.util.UUID;

/// ONE creation form persisting the full visible state:
/// EVERYTHING is validated before any call — a failed submit re-renders
/// the TYPED draft with per-field hints, never stored state. There is NO
/// size input: a confirmed match's size always resolves from the ballot
/// presets (the retired {@code requiredTeamSize} radios are gone from the
/// form and this draft with them).
record MatchDraft(
        String startDate,
        String startTime,
        String closesPreset,
        String label,
        Integer durationMinutes,
        UUID teamId,
        Map<String, String> fieldErrors) {

    static final String FIELD_DURATION = "durationMinutes";

    static final String FIELD_START_DATE = "startDate";
    static final String FIELD_START_TIME = "startTime";
    static final String FIELD_LABEL = "label";
    static final String FIELD_TEAM = "team";
}
