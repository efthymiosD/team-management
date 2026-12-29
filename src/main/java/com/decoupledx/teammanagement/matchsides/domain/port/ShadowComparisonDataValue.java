package com.decoupledx.teammanagement.matchsides.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import java.time.Instant;

public record ShadowComparisonDataValue(
        String status, Instant observedAt, Instant manualCapturedAt,
        RatingPublicationInfo publication, Long seed, String referenceVersion, ShadowSelectionDataValue selection,
        boolean resultAvailable, Boolean referenceLineupChanged, Boolean candidateLineupChanged, Boolean currentLineupChanged,
        boolean missingActualPriors, ShadowPlayedForecastDataValue paired) {}
