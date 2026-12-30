package com.decoupledx.teammanagement.matchsides.adapter.listeners;

import com.decoupledx.common.event.DomainEventListener;
import com.decoupledx.common.event.OnDomainEvent;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotClosed;
import com.decoupledx.teammanagement.matchsides.domain.port.AutomaticProposalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchBallotClosedListener implements DomainEventListener {

    private final AutomaticProposalService proposals;

    @OnDomainEvent
    public void ballotClosed(MatchBallotClosed event) {
        proposals.ballotClosed(event);
    }
}
