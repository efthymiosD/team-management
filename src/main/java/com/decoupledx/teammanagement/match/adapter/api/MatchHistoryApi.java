package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;
import java.util.UUID;

/// The member-facing match history (REQ-24): the team's recorded results
/// with their squads, score and season — newest kick-off first. Members
/// only (the gate is inside, ADR-0002).
public interface MatchHistoryApi {

    List<MatchHistoryInfo> history(UUID teamId);
}
