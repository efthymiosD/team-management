package com.decoupledx.teammanagement.playerprofile.adapter.listeners;

import com.decoupledx.common.event.DomainEventListener;
import com.decoupledx.common.event.OnDomainEvent;
import com.decoupledx.teammanagement.shared.event.ResultDeleted;
import com.decoupledx.teammanagement.shared.event.ResultEdited;
import com.decoupledx.teammanagement.shared.event.ResultRecorded;
import org.springframework.stereotype.Component;

/**
 * The playerprofile module's event reactions: the Result* events drive the
 * career_stats recompute (recompute-from-source over a batched read of
 * match's results — never delta application). The bodies land with the
 * career-accumulator subtask.
 */
@Component
class PlayerProfileResultListener implements DomainEventListener {

    @OnDomainEvent
    public void onResultRecorded(ResultRecorded event) {
    }

    @OnDomainEvent
    public void onResultEdited(ResultEdited event) {
    }

    @OnDomainEvent
    public void onResultDeleted(ResultDeleted event) {
    }
}
