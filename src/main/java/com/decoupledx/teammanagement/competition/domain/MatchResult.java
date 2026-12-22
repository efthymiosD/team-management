package com.decoupledx.teammanagement.competition.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.competition.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.competition.domain.port.RecordedSideDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.Getter;

/**
 * A recorded match result: the final score plus the two sides snapshotted
 * from the match's frozen roster. Exactly one identity is present — an app
 * result (match row) or a legacy-imported one (dataset id + source row).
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
    private final List<RecordedSideDataValue> sides;
    private final UUID createdBy;
    private int scoreA;
    private int scoreB;
    private UUID updatedBy;
    private final Instant createdAt;
    private Instant updatedAt;
    private long version;

    private MatchResult(UUID id, UUID matchId, UUID teamId, UUID seasonId, String datasetId,
            Integer sourceRow, List<RecordedSideDataValue> sides, int scoreA, int scoreB, UUID createdBy,
            UUID updatedBy, Instant createdAt, Instant updatedAt, long version) {
        this.id = id;
        this.matchId = matchId;
        this.teamId = teamId;
        this.seasonId = seasonId;
        this.datasetId = datasetId;
        this.sourceRow = sourceRow;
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
            List<RecordedSideDataValue> sides, UUID createdBy, Instant now) {
        return new MatchResult(UUID.randomUUID(), matchId, teamId, seasonId, null, null,
                validateSides(sides), validateScore(scoreA), validateScore(scoreB),
                Objects.requireNonNull(createdBy, "recording profile must not be null"),
                createdBy, now, now, 0L);
    }

    /** Legacy-imported result (the dataset identity carries the uniqueness). */
    static MatchResult imported(UUID teamId, UUID seasonId, String datasetId, int sourceRow,
            int scoreA, int scoreB, List<RecordedSideDataValue> sides, UUID createdBy, Instant now) {
        Objects.requireNonNull(datasetId, "dataset id must not be null");
        Objects.requireNonNull(sourceRow, "source row must not be null");
        return new MatchResult(UUID.randomUUID(), null, teamId, seasonId, datasetId, sourceRow,
                validateSides(sides), validateScore(scoreA), validateScore(scoreB),
                createdBy, createdBy, now, now, 0L);
    }

    static MatchResult from(MatchResultDataValue data) {
        return new MatchResult(data.id(), data.matchId(), data.teamId(), data.seasonId(),
                data.datasetId(), data.sourceRow(), data.sides(), data.scoreA(), data.scoreB(),
                data.createdBy(), data.updatedBy(), data.createdAt(), data.updatedAt(),
                data.version());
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

    private static List<RecordedSideDataValue> validateSides(List<RecordedSideDataValue> sides) {
        Objects.requireNonNull(sides, "sides must not be null");
        if (sides.isEmpty()) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
        Set<UUID> seen = new LinkedHashSet<>();
        for (RecordedSideDataValue side : sides) {
            if (!seen.add(side.profileId())) {
                throw new BusinessException(ErrorCode.RESULT_PARTICIPANT_DUPLICATED);
            }
        }
        return new ArrayList<>(sides);
    }

    private static int validateScore(int score) {
        if (score < 0) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
        return score;
    }
}
