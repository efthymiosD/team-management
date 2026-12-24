package com.decoupledx.teammanagement.shared.event;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * A team's season was ended and the next one auto-opened (slim routing
 * payload): ranking's reaction materializes the archived ranking rows
 * (recomputed from source at reaction time).
 */
public record SeasonEnded(
        UUID seasonId,
        UUID teamId,
        int sequence,
        UUID endedBy,
        Instant occurredAt) implements DomainEvent {
}
