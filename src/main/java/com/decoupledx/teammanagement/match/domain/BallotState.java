package com.decoupledx.teammanagement.match.domain;

/// The ballot's voting state: OPEN until the smallest active preset is met,
/// SOFT_LOCKED while a preset is met (a UI signal — over-voting stays
/// possible) and CLOSED (at the close time, an early confirmation or a cancel).
enum BallotState {
    OPEN, SOFT_LOCKED, CLOSED
}
