package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

public record RatingIdentityChanged(UUID actorAccountId, Instant occurredAt) implements DomainEvent {
}
