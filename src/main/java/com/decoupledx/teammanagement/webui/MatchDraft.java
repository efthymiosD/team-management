package com.decoupledx.teammanagement.webui;

import java.util.Map;
import java.util.UUID;

/**
 * The flash-carried creation draft (input-preservation rule): the RAW posted
 * values re-render into the enforced selects (day re-selected, slot
 * re-marked, preset radio re-marked, team re-marked on the aggregate), and
 * the per-field translated errors render as inline hints — a failed submit
 * never shows stored state instead of the typed draft.
 */
record MatchDraft(
        String startDate,
        String startTime,
        String closesPreset,
        String label,
        Integer requiredTeamSize,
        Integer durationMinutes,
        UUID teamId,
        Map<String, String> fieldErrors) {

    static final String FIELD_DURATION = "durationMinutes";

    static final String FIELD_START_DATE = "startDate";
    static final String FIELD_START_TIME = "startTime";
    static final String FIELD_LABEL = "label";
    static final String FIELD_SIZE = "size";
    static final String FIELD_TEAM = "team";
}
