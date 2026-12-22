package com.decoupledx.teammanagement.match.adapter.api;

import java.time.LocalTime;
import java.util.List;

/**
 * The configured kick-off slot facts for the webui's enforced entry
 * (plan-v4 delta + plan-v5 §4): the full grid∩window option list, the venue
 * display/validation zone, and the day-select horizon (presentation-only —
 * the domain rule stays grid + window + strict future).
 */
public record KickOffSlotInfo(List<LocalTime> times, String zoneId, int slotDaysAhead) {
}
