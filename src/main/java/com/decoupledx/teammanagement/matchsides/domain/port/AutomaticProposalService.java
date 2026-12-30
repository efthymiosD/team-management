package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed;

public interface AutomaticProposalService {

    void ballotClosed(MatchBallotClosed event);
}
