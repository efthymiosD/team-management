package com.decoupledx.teammanagement.matchsides.domain.port;

import java.time.Instant;
import java.util.UUID;

public record ProposalStateDataValue(UUID id, UUID teamId, UUID matchId, int generation, long version,
        UUID proposedBy, Instant createdAt, UUID adjustedBy, Instant adjustedAt, UUID finalizedBy, Instant finalizedAt,
        Instant updatedAt, ProposalLineupDataValue lineup, ProposalEvaluationDataValue evaluation) {

    public boolean finalized() {
        return finalizedAt != null;
    }
}
