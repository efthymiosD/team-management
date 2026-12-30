package com.decoupledx.teammanagement.matchsides.domain;

import com.decoupledx.teammanagement.match.adapter.api.MatchBallotCloseInfo;
import java.time.Duration;
import java.time.Instant;

final class ProposalEligibility {

    private static final Duration CAPTURE_TOLERANCE = Duration.ofMinutes(1);
    private static final int FIVE_A_SIDE = 10;
    private static final int SIX_A_SIDE = 12;
    private static final int MIN_ROSTER = 2;
    private static final int MAX_ROSTER = 16;

    private ProposalEligibility() {}

    static boolean eligible(MatchBallotCloseInfo match) {
        return eligible(match.confirmedSize(), match.roster().size());
    }

    static boolean eligible(Integer confirmedSize, int rosterSize) {
        // The default active presets (5 v 5 / 6 v 6) — the reserved formats
        // (15/18) never generate proposals; the roster stays within the
        // balancing bounds.
        return (confirmedSize != null && (confirmedSize == FIVE_A_SIDE || confirmedSize == SIX_A_SIDE))
                && rosterSize >= MIN_ROSTER && rosterSize <= MAX_ROSTER;
    }

    static boolean timely(Instant cutoff, Instant kickoff, Instant now) {
        return !now.isBefore(cutoff) && !now.isAfter(cutoff.plus(CAPTURE_TOLERANCE)) && now.isBefore(kickoff);
    }
}
