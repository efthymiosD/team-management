package com.decoupledx.teammanagement.matchsides.adapter.listeners;

import com.decoupledx.common.event.DomainEventListener;
import com.decoupledx.common.event.OnDomainEvent;
import com.decoupledx.teammanagement.match.adapter.api.MatchBallotFrozen;
import com.decoupledx.teammanagement.matchsides.domain.port.AutomaticProposalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchBallotFrozenListener implements DomainEventListener {

    private final AutomaticProposalService proposals;

    @OnDomainEvent
    public void ballotFrozen(MatchBallotFrozen event) {
        proposals.ballotFrozen(event);
    }
}
