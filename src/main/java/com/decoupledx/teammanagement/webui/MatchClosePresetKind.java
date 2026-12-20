package com.decoupledx.teammanagement.webui;

/**
 * Presentation-only mirror of the stored close-preset values (the webui never
 * imports the match module's domain types — ADR-0001 rule 9).
 */
enum MatchClosePresetKind {
    KICKOFF, ONE_HOUR, TWO_HOURS, SIX_HOURS, TWENTY_FOUR_HOURS
}
