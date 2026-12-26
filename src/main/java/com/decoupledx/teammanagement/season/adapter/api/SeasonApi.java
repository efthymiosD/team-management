package com.decoupledx.teammanagement.season.adapter.api;

import java.util.List;
import java.util.UUID;

/// The season module's surface: the write-path open-season edge consumed by
/// match's result recording (synchronous stamp), the admin end (close +
/// auto-open in one transaction) and the member season list. The locking
/// variant is the per-team serialization point for every stats write.
public interface SeasonApi {

    /// The team's OPEN season, created lazily as Season 1 when missing.
    SeasonInfo openSeasonForTeam(UUID teamId);

    /// The open season row FOR UPDATE (locking read; same lazy creation).
    SeasonInfo lockOpenSeasonForTeam(UUID teamId);

    /// Ends the team's OPEN season and auto-opens the next (team admins
    /// only); a second end on the same season is the honest
    /// SEASON\_ALREADY\_ENDED conflict.
    SeasonEndInfo endSeason(UUID teamId);

    /// The team's seasons, oldest first (members only).
    List<SeasonInfo> seasons(UUID teamId);

    /// Trusted read of the team's timeline; request callers must authorize separately.
    List<SeasonInfo> seasonHistory(UUID teamId);

    /// Trusted archive input: closed seasons through the target, or empty for a
    /// target that is not closed in this team.
    List<UUID> closedSeasonsThrough(UUID teamId, UUID seasonId);
}
