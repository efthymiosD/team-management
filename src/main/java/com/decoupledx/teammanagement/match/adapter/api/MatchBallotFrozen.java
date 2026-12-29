package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

public record MatchBallotFrozen(UUID teamId, UUID matchId, Instant occurredAt) implements DomainEvent {
}
