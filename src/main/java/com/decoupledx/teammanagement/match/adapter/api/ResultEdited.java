package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * A match result's scores were edited (slim routing payload — no
 * before-state; reactions recompute from source).
 */
public record ResultEdited(
        UUID resultId,
        UUID teamId,
        UUID seasonId,
        UUID matchId,
        String datasetId,
        Integer sourceRow,
        UUID recordedBy,
        Instant occurredAt) implements DomainEvent {
}
