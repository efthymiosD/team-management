package com.decoupledx.teammanagement.matchsides.adapter.api;

import com.decoupledx.teammanagement.matchsides.domain.port.ProposalService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchSidesApiImpl implements MatchSidesApi {

    private final ProposalService proposals;

    @Override
    public ProposalInfo propose(UUID teamId, UUID matchId) {
        return ProposalInfo.from(proposals.propose(teamId, matchId));
    }

    @Override
    public ProposalInfo proposal(UUID teamId, UUID matchId) {
        return ProposalInfo.from(proposals.proposal(teamId, matchId));
    }

    @Override
    public ProposalInfo swap(UUID teamId, UUID matchId, UUID playerA, UUID playerB) {
        return ProposalInfo.from(proposals.swap(teamId, matchId, playerA, playerB));
    }

    @Override
    public ProposalInfo regenerate(UUID teamId, UUID matchId) {
        return ProposalInfo.from(proposals.regenerate(teamId, matchId));
    }

    @Override
    public ProposalInfo finalizeProposal(UUID teamId, UUID matchId) {
        return ProposalInfo.from(proposals.finalizeProposal(teamId, matchId));
    }
}
