package com.decoupledx.teammanagement.season.domain.port;

import com.decoupledx.teammanagement.season.adapter.api.SeasonEndInfo;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import java.util.List;
import java.util.UUID;

/**
 * Inbound port for the per-team season lifecycle: the admin end (close +
 * auto-open the next in ONE transaction — the archive materialization is
 * ranking's SeasonEnded reaction) and the member season list. The lazy
 * Season 1 open is the write-path edge ({@code SeasonApi}).
 */
public interface SeasonLifecycleService {

    /**
     * Ends the team's OPEN season and auto-opens the next (sequence + 1)
     * in one transaction; a team with no open season is the honest
     * SEASON_ALREADY_ENDED conflict. The Result* writes crossing the
     * boundary stamp by the open season at THEIR write time.
     */
    SeasonEndInfo endSeason(UUID teamId);

    /** The team's seasons, oldest first (the open one included). */
    List<SeasonInfo> seasons(UUID teamId);
}
