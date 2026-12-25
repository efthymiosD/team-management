package com.decoupledx.teammanagement.match.adapter.api;

import java.util.List;
import java.util.UUID;

/**
 * One match on the aggregate page: the standard MatchView
 * plus its team attribution, the viewer's admin state there, and the close
 * preset (the display label is i18n-presentation, not payload).
 */
public record MatchWithTeamInfo(
        MatchInfo match,
        UUID teamId,
        String teamName,
        String teamLogoPath,
        boolean isAdmin,
        String closesPreset,
        boolean kickedOff,
        List<MatchParticipantInfo> liveRoster) {
}
