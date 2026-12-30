package com.decoupledx.teammanagement.match.adapter.web;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/// The roster-replacement payload on a CONFIRMED match: the member leaving
/// the captured roster and either a teammate (pending members included) or
/// one guest (inProfileId absent).
record MatchReplaceRosterRequest(@NotNull UUID outProfileId, UUID inProfileId) {
}
