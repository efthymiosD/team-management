package com.decoupledx.teammanagement.match.domain;

/**
 * How a match was confirmed: lazily at quorum (opt-ins ≥ required team size,
 * D8) or by an explicit admin action (rule 8). NULL (absent) means
 * unconfirmed — the confirmation lifecycle is a later subtask's state
 * machine.
 */
enum MatchConfirmationSource {
    QUORUM, MANUAL
}
