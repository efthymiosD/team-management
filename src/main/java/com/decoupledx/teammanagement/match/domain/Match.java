package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/// An announced game with a participation ballot. The voting window opens at
/// creation (no branch) and closes at {@code voting_closes_at}: the admin's
/// override (≤ start, kept as audit) or the match start itself. The status
/// and ballot state ride on the row from the start (DRAFT / OPEN) — their
/// lifecycle is the state machine's, not creation's.
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class Match {

    static final int LABEL_MAX_LENGTH = 200;

    private UUID id;
    private UUID teamId;
    private String label;
    private Instant startsAt;
    private Instant votingClosesAt;
    private MatchClosePreset closesPreset;
    private MatchStatus status;
    private BallotState ballotState;
    private Integer confirmedSize;
    private Integer durationMinutes;
    private Instant confirmedAt;
    private MatchConfirmationSource confirmationSource;
    private Instant cancelledAt;
    private UUID createdBy;
    private Instant createdAt;
    private Instant lockedAt;

    private Match(UUID id, UUID teamId, String label, Instant startsAt, Instant votingClosesAt,
            MatchClosePreset closesPreset, MatchStatus status, BallotState ballotState,
            Integer confirmedSize, Integer durationMinutes, Instant confirmedAt,
            MatchConfirmationSource confirmationSource, Instant cancelledAt,
            UUID createdBy, Instant createdAt, Instant lockedAt) {
        this.id = id;
        this.teamId = teamId;
        this.label = label;
        this.startsAt = startsAt;
        this.votingClosesAt = votingClosesAt;
        this.closesPreset = closesPreset;
        this.status = status;
        this.ballotState = ballotState;
        this.confirmedSize = confirmedSize;
        this.durationMinutes = durationMinutes;
        this.confirmedAt = confirmedAt;
        this.confirmationSource = confirmationSource;
        this.cancelledAt = cancelledAt;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.lockedAt = lockedAt;
    }

    static Match create(UUID teamId, Instant startsAt, MatchClosePreset closesPreset, String label,
            Integer durationMinutes, UUID createdBy, Instant now) {
        Objects.requireNonNull(teamId, "team id must not be null");
        Objects.requireNonNull(startsAt, "match start must not be null");
        Objects.requireNonNull(createdBy, "creating profile must not be null");
        Objects.requireNonNull(durationMinutes, "match duration must not be null");
        // Strict future — startsAt ≤ now rejects (an exactly-now
        // kick-off is de facto unselectable).
        if (!startsAt.isAfter(now)) {
            throw new BusinessException(ErrorCode.MATCH_KICKOFF_IN_PAST);
        }
        return new Match(UUID.randomUUID(), teamId, normalizeLabel(label), startsAt,
                closesPreset.resolveClose(startsAt), closesPreset, MatchStatus.DRAFT,
                BallotState.OPEN, null, durationMinutes, null, null, null, createdBy, now,
                null);
    }

    static Match from(MatchDataValue data) {
        return new Match(data.id(), data.teamId(), data.label(), data.startsAt(),
                data.votingClosesAt(), MatchClosePreset.valueOf(data.closesPreset()),
                MatchStatus.valueOf(data.status()), BallotState.valueOf(data.ballotState()),
                data.confirmedSize(), data.durationMinutes(), data.confirmedAt(),
                data.confirmationSource() == null ? null
                        : MatchConfirmationSource.valueOf(data.confirmationSource()),
                data.cancelledAt(), data.createdBy(), data.createdAt(), data.lockedAt());
    }

    /// Stamps an automatic close-time confirmation — never re-stamps.
    void confirmAuto(int confirmedSize, Instant at) {
        confirm(MatchConfirmationSource.AUTO, confirmedSize, at);
    }

    /// Stamps a manual confirmation (early close or fill-in flow).
    void confirmManual(int confirmedSize, Instant at) {
        confirm(MatchConfirmationSource.MANUAL, confirmedSize, at);
    }

    private void confirm(MatchConfirmationSource source, int confirmedSize, Instant at) {
        if (status != MatchStatus.DRAFT) {
            throw new BusinessException(ErrorCode.MATCH_IMMUTABLE);
        }
        this.status = MatchStatus.CONFIRMED;
        this.confirmedAt = at.truncatedTo(ChronoUnit.MICROS);
        this.confirmationSource = source;
        this.confirmedSize = confirmedSize;
    }

    /// The ballot closes (close time, early confirm, cancel, auto-cancel).
    void closeBallot() {
        ballotState = BallotState.CLOSED;
    }

    /// Admin cancel before start; the ballot closes immediately.
    void cancel(Instant at) {
        if (status == MatchStatus.CANCELLED || status == MatchStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.MATCH_IMMUTABLE);
        }
        status = MatchStatus.CANCELLED;
        cancelledAt = at.truncatedTo(ChronoUnit.MICROS);
        ballotState = BallotState.CLOSED;
    }

    /// A recorded result stamps the match completed.
    void complete() {
        if (status != MatchStatus.CONFIRMED) {
            throw new BusinessException(ErrorCode.MATCH_IMMUTABLE);
        }
        status = MatchStatus.COMPLETED;
    }

    /// The ballot reaches the smallest active preset (over-voting continues).
    void ballotToSoftLocked() {
        ballotState = BallotState.SOFT_LOCKED;
    }

    /// A withdrawal dropped the count below the met preset (uneven rule).
    void ballotToOpen() {
        ballotState = BallotState.OPEN;
    }

    MatchDataValue toData() {
        return new MatchDataValue(id, teamId, label, startsAt, votingClosesAt,
                closesPreset.name(), status.name(), ballotState.name(), confirmedSize,
                durationMinutes, confirmedAt,
                confirmationSource != null ? confirmationSource.name() : null,
                cancelledAt, createdBy, createdAt, lockedAt);
    }

    private static String normalizeLabel(String label) {
        if (label == null) {
            return null;
        }
        String trimmed = label.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > LABEL_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "match label must be at most " + LABEL_MAX_LENGTH + " characters");
        }
        return trimmed;
    }
}
