package com.decoupledx.teammanagement.competition.domain;

import com.decoupledx.teammanagement.competition.domain.port.SeasonDataValue;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;

/**
 * A team's season: created lazily as Season 1 on the first stats
 * write/import; at most one OPEN season per team (enforced by the
 * partial-unique index). Ending is a real state transition — archive,
 * close, auto-open the next.
 */
@Getter
class Season {

    private final UUID id;
    private final UUID teamId;
    private final int sequence;
    private final Instant startedAt;
    private Instant endedAt;
    private UUID endedBy;

    private Season(UUID id, UUID teamId, int sequence, Instant startedAt, Instant endedAt,
            UUID endedBy) {
        this.id = id;
        this.teamId = teamId;
        this.sequence = sequence;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        this.endedBy = endedBy;
    }

    static Season first(UUID teamId, Instant now) {
        return new Season(UUID.randomUUID(), teamId, 1, now, null, null);
    }

    static Season from(SeasonDataValue data) {
        return new Season(data.id(), data.teamId(), data.sequence(), data.startedAt(),
                data.endedAt(), data.endedBy());
    }

    boolean isOpen() {
        return endedAt == null;
    }

    SeasonDataValue toData() {
        return SeasonDataValue.builder()
                .id(id)
                .teamId(teamId)
                .sequence(sequence)
                .startedAt(startedAt)
                .endedAt(endedAt)
                .endedBy(endedBy)
                .build();
    }
}
