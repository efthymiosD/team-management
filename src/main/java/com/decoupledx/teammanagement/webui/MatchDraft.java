package com.decoupledx.teammanagement.webui;

import java.util.Map;

/**
 * The flash-carried creation draft (input-preservation rule): the RAW posted
 * strings re-render into the date input and re-mark the slot select, and the
 * per-field translated errors render as inline hints — a failed submit never
 * shows stored state instead of the typed draft.
 */
record MatchDraft(
        String startDate,
        String startTime,
        String label,
        Integer requiredTeamSize,
        Map<String, String> fieldErrors) {

    static final String FIELD_START_DATE = "startDate";
    static final String FIELD_START_TIME = "startTime";
    static final String FIELD_LABEL = "label";
    static final String FIELD_SIZE = "size";
}
