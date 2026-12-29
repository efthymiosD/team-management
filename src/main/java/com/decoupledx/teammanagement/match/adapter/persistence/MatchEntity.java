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

    @Column(name = "required_team_size", nullable = false)
    private Integer requiredTeamSize;

    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "confirmation_source")
    private String confirmationSource;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "ballot_freeze_at")
    private Instant ballotFreezeAt;

    MatchEntity(MatchDataValue data) {
        this.id = data.id();
        this.teamId = data.teamId();
        this.label = data.label();
        this.startsAt = data.startsAt();
        this.votingClosesAt = data.votingClosesAt();
        this.closesPreset = data.closesPreset();
        this.requiredTeamSize = data.requiredTeamSize();
        this.durationMinutes = data.durationMinutes();
        this.confirmedAt = data.confirmedAt();
        this.confirmationSource = data.confirmationSource();
        this.createdBy = data.createdBy();
        this.createdAt = data.createdAt();
        this.lockedAt = data.lockedAt();
        this.ballotFreezeAt = data.ballotFreezeAt();
    }

    void syncFrom(MatchDataValue data) {
        this.label = data.label();
        this.startsAt = data.startsAt();
        this.votingClosesAt = data.votingClosesAt();
        this.closesPreset = data.closesPreset();
        this.requiredTeamSize = data.requiredTeamSize();
        this.durationMinutes = data.durationMinutes();
        this.confirmedAt = data.confirmedAt();
        this.confirmationSource = data.confirmationSource();
        this.lockedAt = data.lockedAt();
        this.ballotFreezeAt = data.ballotFreezeAt();
    }

    MatchDataValue toData() {
        return MatchDataValue.builder()
                .id(id)
                .teamId(teamId)
                .label(label)
                .startsAt(startsAt)
                .votingClosesAt(votingClosesAt)
                .closesPreset(closesPreset)
                .requiredTeamSize(requiredTeamSize)
                .durationMinutes(durationMinutes)
                .confirmedAt(confirmedAt)
                .confirmationSource(confirmationSource)
                .createdBy(createdBy)
                .createdAt(createdAt)
                .lockedAt(lockedAt)
                .ballotFreezeAt(ballotFreezeAt)
                .build();
    }
}
