package com.decoupledx.teammanagement.match.domain;

/// A captured close-roster entry's role: SQUAD (the N earliest votes,
/// N = the largest met preset), QUEUE (the waiting queue, vote-time order)
/// or GUEST (a fill-in guest — no profile, no vote).
enum MatchRosterRole {
    SQUAD, QUEUE, GUEST
}
