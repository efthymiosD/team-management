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

/**
 * A member's current opt-in row per match; the PK is the duplicate-ballot
 * guard. ST-03 reads it only (counts + viewer ballots) — the ballot
 * mutations arrive with the voting subtask.
 */
@Entity
@Table(name = "match_ballots")
@IdClass(MatchBallotPk.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class MatchBallotEntity {

    @Id
    @Column(name = "match_id")
    private UUID matchId;

    @Id
    @Column(name = "profile_id")
    private UUID profileId;

    @Column(name = "voted_at", nullable = false)
    private Instant votedAt;
}
