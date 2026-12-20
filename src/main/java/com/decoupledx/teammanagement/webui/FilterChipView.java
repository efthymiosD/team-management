package com.decoupledx.teammanagement.webui;

/**
 * One team filter chip (plan-v5 REQ-19): plain links, multi-select, no-JS
 * functional; the href toggles the team in the comma-separated filter.
 */
record FilterChipView(String teamId, String name, boolean selected, String href) {
}
