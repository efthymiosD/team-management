package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * An announced game with a participation vote. The voting window opens at
 * creation (D12 — no branch) and closes at {@code voting_closes_at}: the
 * admin's override (≤ start, kept as audit) or the match start itself. The
 * confirmation and kick-off lock columns exist on the row from the start
 * (NULL) — their lifecycle is the state machine's, not creation's.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class Match {

    static final int LABEL_MAX_LENGTH = 200;

    private UUID id;
    private UUID teamId;
    private String label;
    private Instant startsAt;
    private Instant votingClosesAt;
    private Instant deadlineOverride;
    private MatchTeamSize requiredTeamSize;
    private Instant confirmedAt;
    private MatchConfirmationSource confirmationSource;
    private UUID createdBy;
    private Instant createdAt;
    private Instant lockedAt;

    private Match(UUID id, UUID teamId, String label, Instant startsAt, Instant votingClosesAt,
            Instant deadlineOverride, MatchTeamSize requiredTeamSize, Instant confirmedAt,
            MatchConfirmationSource confirmationSource, UUID createdBy, Instant createdAt,
            Instant lockedAt) {
        this.id = id;
        this.teamId = teamId;
        this.label = label;
        this.startsAt = startsAt;
        this.votingClosesAt = votingClosesAt;
        this.deadlineOverride = deadlineOverride;
        this.requiredTeamSize = requiredTeamSize;
        this.confirmedAt = confirmedAt;
        this.confirmationSource = confirmationSource;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.lockedAt = lockedAt;
    }

    static Match create(UUID teamId, Instant startsAt, Instant closesAt, String label,
            int requiredTeamSize, UUID createdBy, Instant now) {
        Objects.requireNonNull(teamId, "team id must not be null");
        Objects.requireNonNull(startsAt, "match start must not be null");
        Objects.requireNonNull(createdBy, "creating profile must not be null");
        return new Match(UUID.randomUUID(), teamId, normalizeLabel(label), startsAt,
                resolveDeadline(startsAt, closesAt), closesAt, MatchTeamSize.of(requiredTeamSize),
                null, null, createdBy, now, null);
    }

    static Match from(MatchDataValue data) {
        return new Match(data.id(), data.teamId(), data.label(), data.startsAt(),
                data.votingClosesAt(), data.deadlineOverride(),
                MatchTeamSize.of(data.requiredTeamSize()), data.confirmedAt(),
                data.confirmationSource() == null ? null
                        : MatchConfirmationSource.valueOf(data.confirmationSource()),
                data.createdBy(), data.createdAt(), data.lockedAt());
    }

    /** Stamps the confirmation (D8 quorum or rule 8 manual) — never re-stamps. */
    void confirm(MatchConfirmationSource source, Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
        this.confirmationSource = source;
    }

    /** D7: the confirmation columns reset together, never partially. */
    void deConfirm() {
        this.confirmedAt = null;
        this.confirmationSource = null;
    }

    void changeTeamSize(int teamSize) {
        this.requiredTeamSize = MatchTeamSize.of(teamSize);
    }

    MatchDataValue toData() {
        return MatchDataValue.builder()
                .id(id)
                .teamId(teamId)
                .label(label)
                .startsAt(startsAt)
                .votingClosesAt(votingClosesAt)
                .deadlineOverride(deadlineOverride)
                .requiredTeamSize(requiredTeamSize.players())
                .confirmedAt(confirmedAt)
                .confirmationSource(confirmationSource != null ? confirmationSource.name() : null)
                .createdBy(createdBy)
                .createdAt(createdAt)
                .lockedAt(lockedAt)
                .build();
    }

    /**
     * The D12 deadline rule: {@code voting_closes_at = closesAt ?: starts_at};
     * a close after the start is a business rejection, a close equal to the
     * start is the default case (DRV-6) and still audits the admin's choice.
     */
    private static Instant resolveDeadline(Instant startsAt, Instant closesAt) {
        if (closesAt == null) {
            return startsAt;
        }
        if (closesAt.isAfter(startsAt)) {
            throw new BusinessException(ErrorCode.MATCH_DEADLINE_INVALID);
        }
        return closesAt;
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
