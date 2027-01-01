package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.RecordedSideDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.Getter;

/**
 * A recorded match result: the final score plus the two actual named sides.
 * Exactly one identity is present — an app
 * result (match row) or an imported one (batch id + source row).
 * `seasonId` is the team's open season at WRITE time (a result recorded after
 * a season boundary belongs to the new season).
 */
@Getter
class MatchResult {

    private final UUID id;
    private final UUID matchId;
    private final UUID teamId;
    private final UUID seasonId;
    private final String datasetId;
    private final Integer sourceRow;
    private final String importLabel;
    private final String importFingerprint;
    private final List<RecordedSideDataValue> sides;
    private final UUID createdBy;
    private int scoreA;
    private int scoreB;
    private UUID updatedBy;
    private final Instant createdAt;
    private Instant updatedAt;
    private long version;

    private MatchResult(UUID id, UUID matchId, UUID teamId, UUID seasonId, String datasetId,
            Integer sourceRow, String importLabel, String importFingerprint,
            List<RecordedSideDataValue> sides, int scoreA, int scoreB, UUID createdBy, UUID updatedBy,
            Instant createdAt, Instant updatedAt, long version) {
        this.id = id;
        this.matchId = matchId;
        this.teamId = teamId;
        this.seasonId = seasonId;
        this.datasetId = datasetId;
        this.sourceRow = sourceRow;
        this.importLabel = importLabel;
        this.importFingerprint = importFingerprint;
        this.sides = List.copyOf(sides);
        this.scoreA = scoreA;
        this.scoreB = scoreB;
        this.createdBy = createdBy;
        this.updatedBy = updatedBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.version = version;
    }

    /** App-recorded result (the match row carries the identity). */
    static MatchResult record(UUID matchId, UUID teamId, UUID seasonId, int scoreA, int scoreB,
            ResultLineup lineup, UUID createdBy, Instant now) {
        return create(matchId, teamId, seasonId, null, null, null, null, scoreA, scoreB, lineup,
                createdBy, now);
    }

    /// Imported result (the batch identity carries the uniqueness); `label`
    /// is the history label and `fingerprint` the persisted duplicate guard.
    static MatchResult imported(UUID teamId, UUID seasonId, String datasetId, int sourceRow,
            String label, String fingerprint, int scoreA, int scoreB,
            List<RecordedSideDataValue> sides, UUID createdBy, Instant now) {
        Objects.requireNonNull(datasetId, "batch id must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        return create(null, teamId, seasonId, datasetId, sourceRow, label, fingerprint, scoreA,
                scoreB, ResultLineup.imported(sides), createdBy, now);
    }

    private static MatchResult create(UUID matchId, UUID teamId, UUID seasonId, String datasetId, Integer sourceRow,
            String importLabel, String importFingerprint, int scoreA, int scoreB, ResultLineup lineup,
            UUID createdBy, Instant now) {
        return new MatchResult(UUID.randomUUID(), matchId, teamId, seasonId, datasetId, sourceRow,
                importLabel, importFingerprint, lineup.sides(), validateScore(scoreA),
                validateScore(scoreB),
                Objects.requireNonNull(createdBy, "recording profile must not be null"), createdBy, now, now, 0L);
    }

    static MatchResult from(MatchResultDataValue data) {
        return new MatchResult(data.id(), data.matchId(), data.teamId(), data.seasonId(),
                data.datasetId(), data.sourceRow(), data.importLabel(), data.importFingerprint(),
                data.sides(), data.scoreA(), data.scoreB(), data.createdBy(), data.updatedBy(),
                data.createdAt(), data.updatedAt(), data.version());
    }

    /** A score edit flips the outcome; the sides are immutable after recording. */
    void editScores(int scoreA, int scoreB, UUID editedBy, Instant now) {
        this.scoreA = validateScore(scoreA);
        this.scoreB = validateScore(scoreB);
        this.updatedBy = Objects.requireNonNull(editedBy, "editing profile must not be null");
        this.updatedAt = now;
    }

    MatchResultDataValue toData() {
        return MatchResultDataValue.builder()
                .id(id)
                .matchId(matchId)
                .teamId(teamId)
                .seasonId(seasonId)
                .datasetId(datasetId)
                .sourceRow(sourceRow)
                .importLabel(importLabel)
                .importFingerprint(importFingerprint)
                .sides(sides)
                .scoreA(scoreA)
                .scoreB(scoreB)
                .createdBy(createdBy)
                .updatedBy(updatedBy)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .version(version)
                .build();
    }

    private static int validateScore(int score) {
        if (score < 0) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
        return score;
    }
}
