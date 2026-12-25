package com.decoupledx.teammanagement.match.domain;

/**
 * How a match was confirmed: lazily at quorum (opt-ins ≥ required team size)
 * or by an explicit admin action. NULL (absent) means unconfirmed — the
 * confirmation lifecycle is a later write's state machine.
 */
enum MatchConfirmationSource {
    QUORUM, MANUAL
}
