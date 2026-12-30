package com.decoupledx.teammanagement.match.domain;

/// How a match was confirmed: automatically at the close time from a
/// SOFT\_LOCKED ballot, or explicitly by an admin (pre-close early close or
/// the post-close fill-in flow). NULL (absent) means unconfirmed — the
/// confirmation lifecycle is a later write's state machine.
enum MatchConfirmationSource {
    AUTO, MANUAL
}
