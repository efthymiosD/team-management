package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * A match result was recorded (slim routing payload — reactions recompute
 * from source): the result identity, its season stamp and the acting
 * admin. Legacy-imported rows carry the dataset identity instead of a
 * match id.
 */
public record ResultRecorded(
        UUID resultId,
        UUID teamId,
        UUID seasonId,
        UUID matchId,
        String datasetId,
        Integer sourceRow,
        UUID recordedBy,
        Instant occurredAt) implements DomainEvent {
}
