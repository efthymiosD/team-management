package com.decoupledx.teammanagement.match.adapter.config;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;

/// The venue opening-window + display-zone configuration: ONE daily window,
/// no overnight — `opensAt < closesAt`
/// and a valid IANA `timezone` FAIL FAST at binding (a config defect is
/// a boot failure, never a request error). `slotDaysAhead` is the
/// webui's enforced day-select horizon (presentation-only — the domain rule
/// stays grid + window + strict future).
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
            ZoneId.of(timezone);
        } catch (DateTimeException invalidZone) {
            throw new IllegalStateException(
                    "app.match.venue.timezone is not a valid IANA zone id: " + timezone);
        }
        if (slotDaysAhead == null || slotDaysAhead < 1) {
            throw new IllegalStateException(
                    "app.match.venue.slot-days-ahead must be a positive number of days");
        }
    }
}
