package com.decoupledx.teammanagement.match.adapter.config;

import java.time.LocalTime;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The venue opening-window + display-zone configuration (plan-v4 delta D16,
 * plan-v5 §4): ONE daily window, no overnight — {@code opensAt < closesAt}
 * and a valid IANA {@code timezone} FAIL FAST at binding (a config defect is
 * a boot failure, never a request error). {@code slotDaysAhead} is the
 * webui's enforced day-select horizon (presentation-only — the domain rule
 * stays grid + window + strict future).
 */
@ConfigurationProperties("app.match.venue")
public record MatchVenueProperties(LocalTime opensAt, LocalTime closesAt, String timezone,
        Integer slotDaysAhead) {

    public MatchVenueProperties {
        if (opensAt == null || closesAt == null || !opensAt.isBefore(closesAt)) {
            throw new IllegalStateException(
                    "app.match.venue.opens-at must be before app.match.venue.closes-at "
                            + "(one daily window — overnight windows are out)");
        }
        try {
            java.time.ZoneId.of(timezone);
        } catch (java.time.DateTimeException invalidZone) {
            throw new IllegalStateException(
                    "app.match.venue.timezone is not a valid IANA zone id: " + timezone);
        }
        if (slotDaysAhead == null || slotDaysAhead < 1) {
            throw new IllegalStateException(
                    "app.match.venue.slot-days-ahead must be a positive number of days");
        }
    }
}
