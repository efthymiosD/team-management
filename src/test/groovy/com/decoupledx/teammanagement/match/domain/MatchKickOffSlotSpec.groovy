package com.decoupledx.teammanagement.match.domain

import com.decoupledx.common.error.BusinessException
import com.decoupledx.teammanagement.shared.ErrorCode
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import spock.lang.Specification

/**
 * The kick-off slot rules (plan-v4 delta D16–D18), framework-free: the
 * grid + window evaluate on the VENUE-ZONE WALL CLOCK (a non-whole-hour
 * offset zone proves the wall-clock test is authoritative, not the epoch
 * arithmetic), opens is inclusive / closes exclusive (ack 4), slotTimes is
 * the static grid∩window list, and zone rules resolve DST per date
 * (one summer + one winter instant).
 */
class MatchKickOffSlotSpec extends Specification {

    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw")
    private static final KickOffSlotRules RULES =
            new KickOffSlotRules(WARSAW, LocalTime.of(10, 0), LocalTime.of(22, 0))

    def "the grid is the venue-zone wall-clock minute, not epoch arithmetic"() {
        expect:
        rules.onGrid(time) == onGrid

        where:
        rules                                           || time               || onGrid
        new KickOffSlotRules(WARSAW, LocalTime.of(10, 0), LocalTime.of(22, 0)) || LocalTime.of(17, 0)  || true
        new KickOffSlotRules(WARSAW, LocalTime.of(10, 0), LocalTime.of(22, 0)) || LocalTime.of(17, 30) || true
        new KickOffSlotRules(WARSAW, LocalTime.of(10, 0), LocalTime.of(22, 0)) || LocalTime.of(18, 15) || false
        // Asia/Kathmandu (+05:45): a UTC :00/:30 instant IS a :45 wall clock —
        // the epoch floorMod check would pass here, the wall-clock test rejects.
        new KickOffSlotRules(ZoneId.of("Asia/Kathmandu"), LocalTime.of(10, 0), LocalTime.of(22, 0)) || LocalTime.of(14, 45) || false
    }

    def "window containment: opens INCLUSIVE, closes EXCLUSIVE (ack 4)"() {
        expect:
        RULES.contains(time) == inside

        where:
        time                 || inside
        LocalTime.of(10, 0)  || true
        LocalTime.of(12, 30) || true
        LocalTime.of(21, 30) || true
        LocalTime.of(22, 0)  || false
        LocalTime.of(7, 0)   || false
        LocalTime.of(23, 0)  || false
    }

    def "slotTimes is the grid∩window list: 10:00 … 21:30 for the default window"() {
        expect:
        RULES.slotTimes() == (10..21).collect { hour -> [LocalTime.of(hour, 0), LocalTime.of(hour, 30)] }
                .flatten()
        RULES.slotTimes().first() == LocalTime.of(10, 0)
        RULES.slotTimes().last() == LocalTime.of(21, 30)
    }

    def "an off-grid opening start rounds UP on the grid; a wrap produces no slots"() {
        expect:
        new KickOffSlotRules(WARSAW, LocalTime.of(10, 15), LocalTime.of(12, 0)).slotTimes()
                == [LocalTime.of(10, 30), LocalTime.of(11, 0), LocalTime.of(11, 30)]
        and: "a start too close to closing wraps — honestly empty"
        new KickOffSlotRules(WARSAW, LocalTime.of(23, 50), LocalTime.of(23, 55)).slotTimes() == []
    }

    def "validateInstant resolves DST per date: one summer (+2) and one winter (+1) instant"() {
        when: "a summer on-grid inside-window kick-off (17:00 CEST)"
        RULES.validateInstant(Instant.parse("2026-09-05T15:00:00Z"))
        then:
        noExceptionThrown()

        when: "a summer off-grid kick-off (18:15 CEST, inside the window)"
        RULES.validateInstant(Instant.parse("2026-09-05T16:15:00Z"))
        then:
        def offGrid = thrown(BusinessException)
        offGrid.errorCode() == ErrorCode.MATCH_KICK_OFF_NOT_ON_GRID

        when: "a summer on-grid OUTSIDE the window (07:00 CEST)"
        RULES.validateInstant(Instant.parse("2026-09-05T05:00:00Z"))
        then:
        def outside = thrown(BusinessException)
        outside.errorCode() == ErrorCode.MATCH_KICK_OFF_OUTSIDE_OPENING

        when: "a winter on-grid inside-window kick-off (17:00 CET — the SAME wall clock one offset later)"
        RULES.validateInstant(Instant.parse("2026-12-05T16:00:00Z"))
        then:
        noExceptionThrown()

        when: "a winter outside-window kick-off (06:00 CET)"
        RULES.validateInstant(Instant.parse("2026-12-05T05:00:00Z"))
        then:
        thrown(BusinessException)
    }

    def "the window edges are validated in venue-zone wall clock"() {
        when: "start == opens (10:00 CEST) — inclusive"
        RULES.validateInstant(Instant.parse("2026-09-05T08:00:00Z"))
        then:
        noExceptionThrown()

        when: "start == closes (22:00 CEST) — exclusive"
        RULES.validateInstant(Instant.parse("2026-09-05T20:00:00Z"))
        then:
        def atClose = thrown(BusinessException)
        atClose.errorCode() == ErrorCode.MATCH_KICK_OFF_OUTSIDE_OPENING
    }

    def "remainingSlots: full list for future dates, remaining for today, none for past (REQ-22)"() {
        given: "the server clock is 2026-09-01T10:00:00Z = 12:00 Warsaw (CEST)"
        def now = Instant.parse("2026-09-01T10:00:00Z")

        expect: "a future date offers the FULL grid∩window list"
        RULES.remainingSlots(LocalDate.parse("2026-09-05"), now) == RULES.slotTimes()
        and: "today keeps only the slots STRICTLY after 12:00 Warsaw (12:00 itself is gone)"
        RULES.remainingSlots(LocalDate.parse("2026-09-01"), now)
                == RULES.slotTimes().findAll { it.isAfter(LocalTime.of(12, 0)) }
        and: "a past date offers nothing"
        RULES.remainingSlots(LocalDate.parse("2026-08-31"), now) == []
    }
}
