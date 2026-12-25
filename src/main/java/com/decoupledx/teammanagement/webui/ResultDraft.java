package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The result-entry disclosure's submitted-but-rejected draft: the RAW
 * posted values re-render into the score inputs and side selects for the
 * SAME match (the input-preservation rule).
 */
record ResultDraft(UUID matchId, String scoreA, String scoreB,
        List<String> sideA, List<String> sideB, Map<String, String> fieldErrors) {

    static final String FIELD_SIDES = "sides";
}
