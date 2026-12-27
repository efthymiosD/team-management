package com.decoupledx.teammanagement.playerprofile.adapter.api;

public record RatingSourceInfo(long resultRevision, long identityRevision, String modelVersion,
        String eligibilityVersion) {
}
