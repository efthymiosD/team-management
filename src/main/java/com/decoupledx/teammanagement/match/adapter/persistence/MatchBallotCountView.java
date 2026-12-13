package com.decoupledx.teammanagement.match.adapter.persistence;

import java.util.UUID;

/** The grouped ballot-count row behind {@link MatchBallotJpaRepository#countsByMatch}. */
interface MatchBallotCountView {

    UUID getMatchId();

    long getTotal();
}
