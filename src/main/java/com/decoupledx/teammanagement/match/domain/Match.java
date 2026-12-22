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
    private MatchClosePreset closesPreset;
    private MatchTeamSize requiredTeamSize;
    private Instant confirmedAt;
    private MatchConfirmationSource confirmationSource;
    private UUID createdBy;
    private Instant createdAt;
    private Instant lockedAt;

    private Match(UUID id, UUID teamId, String label, Instant startsAt, Instant votingClosesAt,
            MatchClosePreset closesPreset, MatchTeamSize requiredTeamSize, Instant confirmedAt,
            MatchConfirmationSource confirmationSource, UUID createdBy, Instant createdAt,
            Instant lockedAt) {
        this.id = id;
        this.teamId = teamId;
        this.label = label;
        this.startsAt = startsAt;
        this.votingClosesAt = votingClosesAt;
        this.closesPreset = closesPreset;
        this.requiredTeamSize = requiredTeamSize;
        this.confirmedAt = confirmedAt;
        this.confirmationSource = confirmationSource;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.lockedAt = lockedAt;
    }

    static Match create(UUID teamId, Instant startsAt, MatchClosePreset closesPreset, String label,
            int requiredTeamSize, UUID createdBy, Instant now) {
        Objects.requireNonNull(teamId, "team id must not be null");
        Objects.requireNonNull(startsAt, "match start must not be null");
        Objects.requireNonNull(createdBy, "creating profile must not be null");
        // REQ-21: strict future — startsAt ≤ now rejects (an exactly-now
        // kick-off is de facto unselectable).
        if (!startsAt.isAfter(now)) {
            throw new BusinessException(ErrorCode.MATCH_KICKOFF_IN_PAST);
        }
        return new Match(UUID.randomUUID(), teamId, normalizeLabel(label), startsAt,
                closesPreset.resolveClose(startsAt), closesPreset,
                MatchTeamSize.of(requiredTeamSize), null, null, createdBy, now, null);
    }

    static Match from(MatchDataValue data) {
        return new Match(data.id(), data.teamId(), data.label(), data.startsAt(),
                data.votingClosesAt(), MatchClosePreset.valueOf(data.closesPreset()),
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
                .closesPreset(closesPreset.name())
                .requiredTeamSize(requiredTeamSize.players())
                .confirmedAt(confirmedAt)
                .confirmationSource(confirmationSource != null ? confirmationSource.name() : null)
                .createdBy(createdBy)
                .createdAt(createdAt)
                .lockedAt(lockedAt)
                .build();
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
