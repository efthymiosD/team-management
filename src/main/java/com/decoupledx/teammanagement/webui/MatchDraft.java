package com.decoupledx.teammanagement.webui;

import java.util.Map;

/**
 * The flash-carried creation draft (input-preservation rule): the RAW posted
 * strings re-render into the datetime-local inputs, the picked size re-marks
 * its radio, and the per-field translated errors render as inline hints —
 * a failed submit never shows stored state instead of the typed draft.
 */
record MatchDraft(
        String startsAt,
        String closesAt,
        String label,
        Integer requiredTeamSize,
        Map<String, String> fieldErrors) {

    static final String FIELD_STARTS_AT = "startsAt";
    static final String FIELD_CLOSES_AT = "closesAt";
    static final String FIELD_LABEL = "label";
    static final String FIELD_SIZE = "size";
}
