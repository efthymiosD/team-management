package com.decoupledx.teammanagement.matchsides

import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class ProposalTestClock extends Clock {

    private volatile Instant now

    void at(OffsetDateTime time) {
        now = time.toInstant()
    }

    @Override
    Instant instant() {
        now
    }

    @Override
    ZoneId getZone() {
        ZoneOffset.UTC
    }

    @Override
    Clock withZone(ZoneId zone) {
        Clock.fixed(now, zone)
    }
}
