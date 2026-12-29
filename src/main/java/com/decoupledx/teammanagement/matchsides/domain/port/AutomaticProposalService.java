package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFrozen;

public interface AutomaticProposalService {

    void ballotFrozen(MatchBallotFrozen event);
}
