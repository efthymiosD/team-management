package com.decoupledx.teammanagement.season.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

public record SeasonEnded(
        UUID seasonId,
        UUID teamId,
        int sequence,
        UUID endedBy,
        Instant occurredAt) implements DomainEvent {
}
