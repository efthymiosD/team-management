package com.decoupledx.teammanagement.playerprofile.domain.port;

public record RatingSourceDataValue(long resultRevision, long identityRevision, String modelVersion,
        String eligibilityVersion) {
}
