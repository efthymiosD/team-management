package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A frozen post-kick-off participant (denormalized full name, no profile FK
 * — D-P03); written lazily at first post-kick-off access by the finalization
 * subtask, read here.
 */
@Entity
@Table(name = "match_participant_snapshots")
@IdClass(MatchParticipantSnapshotPk.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class MatchParticipantSnapshotEntity {

    @Id
    @Column(name = "match_id")
    private UUID matchId;

    @Id
    @Column(name = "profile_id")
    private UUID profileId;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "voted_at", nullable = false)
    private Instant votedAt;

    MatchParticipantDataValue toData() {
        return new MatchParticipantDataValue(profileId, fullName, votedAt);
    }
}
