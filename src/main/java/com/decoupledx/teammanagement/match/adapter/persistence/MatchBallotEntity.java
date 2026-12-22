package com.decoupledx.teammanagement.match.adapter.persistence;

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
import org.springframework.data.domain.Persistable;

/**
 * A member's current opt-in row per match; the PK is the duplicate-ballot
 * guard. The row is INSERT-only (a retraction DELETEs it, never updates), so
 * it is always new to {@code save()} — without this, the composite-key
 * newness check would silently MERGE a racing duplicate into the winner's
 * row instead of hitting the PK constraint.
 */
@Entity
@Table(name = "match_ballots")
@IdClass(MatchBallotPk.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class MatchBallotEntity implements Persistable<MatchBallotPk> {

    @Id
    @Column(name = "match_id")
    private UUID matchId;

    @Id
    @Column(name = "profile_id")
    private UUID profileId;

    @Column(name = "voted_at", nullable = false)
    private Instant votedAt;

    MatchBallotEntity(UUID matchId, UUID profileId, Instant votedAt) {
        this.matchId = matchId;
        this.profileId = profileId;
        this.votedAt = votedAt;
    }

    @Override
    public MatchBallotPk getId() {
        return new MatchBallotPk(matchId, profileId);
    }

    @Override
    public boolean isNew() {
        return true;
    }
}
