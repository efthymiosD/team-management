package com.decoupledx.teammanagement.match.adapter.api;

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

    @Override
    public MatchInfo create(UUID teamId, Instant startsAt, Instant closesAt, String label,
            int requiredTeamSize) {
        return matchCreation.create(teamId, startsAt, closesAt, label, requiredTeamSize);
    }

    @Override
    public List<MatchInfo> list(UUID teamId) {
        return matchQuery.list(teamId);
    }

    @Override
    public MatchInfo detail(UUID teamId, UUID matchId) {
        return matchQuery.detail(teamId, matchId);
    }
}
