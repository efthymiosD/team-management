package com.decoupledx.teammanagement.match.domain.port;

/// The consolidated ballot-close worker: closes due ballots (auto-confirming
/// from a SOFT\_LOCKED ballot with the largest met preset) and auto-cancels
/// unconfirmed matches at start — one batched, idempotent, retry-safe tick.
public interface MatchBallotCloseJobs {

    void runDue();
}
