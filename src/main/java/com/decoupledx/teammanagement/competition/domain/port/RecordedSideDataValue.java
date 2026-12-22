package com.decoupledx.teammanagement.competition.domain.port;

import com.decoupledx.teammanagement.competition.domain.ResultSide;

import java.util.UUID;

/**
 * One side assignment inside a recorded result: which side (A or B) the
 * player fought on, snapshotted with the denormalized name at record time.
 */
public record RecordedSideDataValue(UUID profileId, ResultSide side, String fullName) {
}
