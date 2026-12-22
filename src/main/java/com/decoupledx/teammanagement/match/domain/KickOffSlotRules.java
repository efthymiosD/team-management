package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The venue's kick-off slot rules (plan-v4 delta D16/D17): the whole/half-hour
 * grid and the one daily opening window are evaluated in VENUE-ZONE
 * wall-clock time — the epoch arithmetic of whole-hour zones is NOT
 * authoritative (a :45-offset zone shifts valid wall-clock picks). Opens is
 * inclusive, closes exclusive (ack 4). Pure domain value, no Spring.
 */
public record KickOffSlotRules(ZoneId zone, LocalTime opens, LocalTime closes) {

    public KickOffSlotRules {
        Objects.requireNonNull(zone, "venue zone must not be null");
        Objects.requireNonNull(opens, "opening time must not be null");
        Objects.requireNonNull(closes, "closing time must not be null");
    }

    /** D18 grid: venue-zone wall-clock minutes 00 or 30. */
    public boolean onGrid(LocalTime time) {
        return time.getMinute() % 30 == 0;
    }

    /** The window: opens INCLUSIVE, closes EXCLUSIVE (ack 4). */
    public boolean contains(LocalTime time) {
        return !time.isBefore(opens) && time.isBefore(closes);
    }

    /** The grid∩window daily option list (static per config) — feeds the checks and the webui select. */
    public List<LocalTime> slotTimes() {
        LocalTime first = opens;
        if (first.getMinute() % 30 != 0) {
            first = first.plusMinutes(30 - first.getMinute() % 30);
        }
        if (first.isBefore(opens)) {
            // Rounding wrapped past midnight against the no-overnight window.
            return List.of();
        }
        List<LocalTime> slots = new ArrayList<>();
        for (LocalTime slot = first; slot.isBefore(closes); slot = slot.plusMinutes(30)) {
            slots.add(slot);
        }
        return List.copyOf(slots);
    }

    /**
     * D17 (authoritative for REST and webui alike): the venue-zone wall clock
     * decides grid + window. Zone rules resolve the offset per date — no
     * manual offset math (DST correctness pinned by the unit spec).
     */
    public void validateInstant(Instant startsAt) {
        ZonedDateTime venue = startsAt.atZone(zone);
        LocalTime time = venue.toLocalTime();
        if (!onGrid(time)) {
            throw new BusinessException(ErrorCode.MATCH_KICK_OFF_NOT_ON_GRID);
        }
        if (!contains(time)) {
            throw new BusinessException(ErrorCode.MATCH_KICK_OFF_OUTSIDE_OPENING);
        }
    }

    /**
     * REQ-22: the remaining slots for a date in the venue zone, computed from
     * the SERVER clock — the ONE implementation the slots endpoint and the
     * form's initial render share. Future dates get the full grid∩window
     * list, today only the slots whose venue-zone instant is strictly after
     * now, past dates nothing.
     */
    public List<LocalTime> remainingSlots(LocalDate date, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, zone);
        if (date.isBefore(today)) {
            return List.of();
        }
        if (date.isAfter(today)) {
            return slotTimes();
        }
        return slotTimes().stream()
                .filter(slot -> date.atTime(slot).atZone(zone).toInstant().isAfter(now))
                .toList();
    }
}
