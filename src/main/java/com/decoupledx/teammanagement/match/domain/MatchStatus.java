package com.decoupledx.teammanagement.match.domain;

/// The match lifecycle: DRAFT until confirmed, CONFIRMED once a preset is
/// met (auto at close time or manual), CANCELLED (admin or automatic at
/// start) and COMPLETED (a result was recorded). CANCELLED and COMPLETED are
/// immutable.
enum MatchStatus {
    DRAFT, CONFIRMED, CANCELLED, COMPLETED
}
