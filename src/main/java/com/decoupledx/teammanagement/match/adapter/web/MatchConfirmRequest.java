package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/// The manual-confirmation payload: only meaningful AFTER the close time —
/// the fill-in flow's additional non-voting teammates and guest count. A
/// pre-close confirm must be sent without payload (the ballot must already
/// be SOFT\_LOCKED).
record MatchConfirmRequest(@Size(max = 64) List<UUID> additionalMembers, Integer guests) {
}
