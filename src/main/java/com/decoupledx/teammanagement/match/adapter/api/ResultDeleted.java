package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * A match result was deleted (slim routing payload — reactions recompute
 * from source, so the deletion needs no carried state).
 */
public record ResultDeleted(
        UUID resultId,
        UUID teamId,
        UUID seasonId,
        UUID matchId,
        String datasetId,
        Integer sourceRow,
        UUID recordedBy,
        Instant occurredAt) implements DomainEvent {
}
