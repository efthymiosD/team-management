package com.decoupledx.teammanagement.matchsides.domain;

import java.util.concurrent.ThreadLocalRandom;

final class ProposalSeeds {

    private static final long SEED_BOUND = 1L << 48;

    private ProposalSeeds() {}

    static long next(long previous) {
        long seed;
        do {
            seed = ThreadLocalRandom.current().nextLong(SEED_BOUND);
        } while (seed == previous);
        return seed;
    }
}
