package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "matches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class MatchEntity {

    @Id
    private UUID id;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    private String label;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "voting_closes_at", nullable = false)
    private Instant votingClosesAt;

    @Column(name = "closes_preset", nullable = false)
    private String closesPreset;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "ballot_state", nullable = false)
    private String ballotState;

    @Column(name = "confirmed_size")
    private Integer confirmedSize;

    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "confirmation_source")
    private String confirmationSource;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "locked_at")
    private Instant lockedAt;

    MatchEntity(MatchDataValue data) {
        this.id = data.id();
        this.teamId = data.teamId();
        this.label = data.label();
        this.startsAt = data.startsAt();
        this.votingClosesAt = data.votingClosesAt();
        this.closesPreset = data.closesPreset();
        this.status = data.status();
        this.ballotState = data.ballotState();
        this.confirmedSize = data.confirmedSize();
        this.durationMinutes = data.durationMinutes();
        this.confirmedAt = data.confirmedAt();
        this.confirmationSource = data.confirmationSource();
        this.cancelledAt = data.cancelledAt();
        this.createdBy = data.createdBy();
        this.createdAt = data.createdAt();
        this.lockedAt = data.lockedAt();
    }

    void syncFrom(MatchDataValue data) {
        this.label = data.label();
        this.startsAt = data.startsAt();
        this.votingClosesAt = data.votingClosesAt();
        this.closesPreset = data.closesPreset();
        this.status = data.status();
        this.ballotState = data.ballotState();
        this.confirmedSize = data.confirmedSize();
        this.durationMinutes = data.durationMinutes();
        this.confirmedAt = data.confirmedAt();
        this.confirmationSource = data.confirmationSource();
        this.cancelledAt = data.cancelledAt();
        this.lockedAt = data.lockedAt();
    }

    MatchDataValue toData() {
        return new MatchDataValue(id, teamId, label, startsAt, votingClosesAt, closesPreset,
                status, ballotState, confirmedSize, durationMinutes, confirmedAt,
                confirmationSource, cancelledAt, createdBy, createdAt, lockedAt);
    }
}
