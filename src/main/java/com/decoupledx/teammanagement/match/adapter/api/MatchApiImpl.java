package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.adapter.config.MatchVenueProperties;
import com.decoupledx.teammanagement.match.domain.KickOffSlotRules;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * Facade over the match module's use-case and query ports — the bean other
 * modules (incl. the webui) use for this module.
 */
@RequiredArgsConstructor
class MatchApiImpl implements MatchApi {

    private final MatchCreationService matchCreation;
    private final MatchQueryService matchQuery;
    private final MatchBallotService matchBallots;
    private final MatchAdministrationService matchAdministration;
    private final KickOffSlotRules kickOffSlots;
    private final MatchVenueProperties venue;

    @Override
    public MatchInfo create(UUID teamId, Instant startsAt, String closesPreset, String label,
            int requiredTeamSize) {
        return matchCreation.create(teamId, startsAt, closesPreset, label, requiredTeamSize);
    }

    @Override
    public List<MatchInfo> list(UUID teamId) {
        return matchQuery.list(teamId);
    }

    @Override
    public MatchInfo detail(UUID teamId, UUID matchId) {
        return matchQuery.detail(teamId, matchId);
    }

    @Override
    public MyMatchesInfo listMyMatches(List<UUID> teamIds) {
        return matchQuery.listMyMatches(teamIds);
    }

    @Override
    public MatchInfo optIn(UUID teamId, UUID matchId) {
        return matchBallots.optIn(teamId, matchId);
    }

    @Override
    public void optOut(UUID teamId, UUID matchId) {
        matchBallots.optOut(teamId, matchId);
    }

    @Override
    public MatchInfo confirm(UUID teamId, UUID matchId) {
        return matchAdministration.confirm(teamId, matchId);
    }

    @Override
    public MatchInfo changeTeamSize(UUID teamId, UUID matchId, int requiredTeamSize) {
        return matchAdministration.changeTeamSize(teamId, matchId, requiredTeamSize);
    }

    @Override
    public KickOffSlotInfo kickOffSlots() {
        return new KickOffSlotInfo(kickOffSlots.slotTimes(), kickOffSlots.zone().getId(),
                venue.slotDaysAhead());
    }

    @Override
    public List<String> remainingKickOffSlots(UUID teamId, String date) {
        return matchQuery.remainingSlots(teamId, date);
    }
}
