package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.match.adapter.config.MatchVenueProperties
import java.time.LocalTime
import spock.lang.Specification

/**
 * The venue configuration fail-fast (plan-v4 delta D16): an inverted/equal
 * window (overnight OUT — ack 3) or an invalid IANA zone id is a CONFIG
 * defect that fails at binding — a boot failure, never a request error.
 */
class MatchVenueConfigSpec extends Specification {

    def "valid properties bind"() {
        expect:
        def venue = new MatchVenueProperties(LocalTime.of(10, 0), LocalTime.of(22, 0),
                "Europe/Warsaw", 60)
        venue.opensAt() == LocalTime.of(10, 0)
        venue.closesAt() == LocalTime.of(22, 0)
        venue.timezone() == "Europe/Warsaw"
    }

    def "an inverted window fails fast"() {
        when:
        new MatchVenueProperties(LocalTime.of(22, 0), LocalTime.of(10, 0), "Europe/Warsaw", 60)
        then:
        thrown(IllegalStateException)
    }

    def "an equal window fails fast (overnight windows OUT — ack 3)"() {
        when:
        new MatchVenueProperties(LocalTime.of(10, 0), LocalTime.of(10, 0), "Europe/Warsaw", 60)
        then:
        thrown(IllegalStateException)
    }

    def "an invalid IANA zone id fails fast"() {
        when:
        new MatchVenueProperties(LocalTime.of(10, 0), LocalTime.of(22, 0), "Mars/Olympus", 60)
        then:
        thrown(IllegalStateException)
    }

    def "missing bounds fail fast"() {
        when:
        new MatchVenueProperties(null, LocalTime.of(22, 0), "Europe/Warsaw", 60)
        then:
        thrown(IllegalStateException)
    }
}
