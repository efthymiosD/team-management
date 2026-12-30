package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchHistoryInfo;
import java.util.List;
import java.util.UUID;

/// The member-facing match-history read (REQ-24): every team member sees the
/// team's recorded match history — per record the exact final squads
/// (snapshot names, members removed later included), the score and the
/// season. Player profiles are NOT reachable from the history read. No new
/// storage; the internal recompute read (resultsForTeam) stays untouched.
public interface MatchHistoryService {

    /// The team's recorded results with their match metadata and season,
    /// newest kick-off first (app-recorded results — a record IS a match);
    /// non-members are rejected.
    List<MatchHistoryInfo> history(UUID teamId);
}
