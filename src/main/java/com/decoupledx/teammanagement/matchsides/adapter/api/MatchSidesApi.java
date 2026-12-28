package com.decoupledx.teammanagement.matchsides.adapter.api;

import java.util.UUID;

/// Team-scoped proposal lifecycle. Reads require team membership; mutations require local team administration.
public interface MatchSidesApi {

    ProposalInfo propose(UUID teamId, UUID matchId);

    ProposalInfo proposal(UUID teamId, UUID matchId);

    ProposalInfo swap(UUID teamId, UUID matchId, UUID playerA, UUID playerB);

    ProposalInfo regenerate(UUID teamId, UUID matchId);

    ProposalInfo finalizeProposal(UUID teamId, UUID matchId);
}
