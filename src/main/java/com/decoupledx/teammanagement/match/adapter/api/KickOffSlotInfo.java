package com.decoupledx.teammanagement.match.adapter.api;

import java.time.LocalTime;
import java.util.List;

/**
 * The configured kick-off slots for the webui's enforced time-select: exactly
 * the venue-zone grid∩window option list plus the venue display/validation
 * zone (the JS hidden-instant contract resolves the offset with it).
 */
public record KickOffSlotInfo(List<LocalTime> times, String zoneId) {
}
