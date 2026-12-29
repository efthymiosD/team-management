package com.decoupledx.teammanagement.matchsides.domain

import spock.lang.Specification

import java.time.Instant

class ProposalEligibilitySpec extends Specification {

    def "only eligible sizes and roster bounds qualify for a proposal"() {
        expect:
        ProposalEligibility.eligible(size, roster) == eligible

        where:
        size | roster | eligible
        10   | 0      | false
        10   | 1      | false
        10   | 2      | true
        12   | 16     | true
        12   | 17     | false
        15   | 9      | false
        18   | 9      | false
    }

    def "automatic capture tolerance includes its last instant but never kickoff"() {
        given:
        def cutoff = Instant.EPOCH

        expect:
        ProposalEligibility.timely(cutoff, cutoff.plusSeconds(kickoff), cutoff.plusNanos(offset)) == timely

        where:
        kickoff | offset          | timely
        3600    | -1              | false
        3600    | 0               | true
        3600    | 60_000_000_000L | true
        3600    | 60_000_000_001L | false
        30      | 29_999_999_999L | true
        30      | 30_000_000_000L | false
    }
}
