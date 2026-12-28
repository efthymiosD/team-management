package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.UUID;

public interface ProposalService {

    ProposalViewDataValue propose(UUID teamId, UUID matchId);

    ProposalViewDataValue proposal(UUID teamId, UUID matchId);

    ProposalViewDataValue swap(UUID teamId, UUID matchId, UUID playerA, UUID playerB);

    ProposalViewDataValue regenerate(UUID teamId, UUID matchId);

    ProposalViewDataValue finalizeProposal(UUID teamId, UUID matchId);
}
