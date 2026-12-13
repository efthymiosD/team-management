package com.decoupledx.teammanagement.webui;

/**
 * One instant as the card renders it: the canonical UTC ISO for
 * <code>&lt;time datetime&gt;</code> plus the truthful UTC text ("Sat 20 Dec
 * 2026, 18:00 UTC") — progressive JS may rewrite the text to browser-local,
 * the attribute stays canonical (design D: never format as local
 * server-side).
 */
record MatchTimeView(String iso, String display) {
}
