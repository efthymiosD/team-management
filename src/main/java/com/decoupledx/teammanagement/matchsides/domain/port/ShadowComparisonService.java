package com.decoupledx.teammanagement.matchsides.domain.port;

import java.util.UUID;

/// Restricted analysis use case; never a source of actionable sides or public views.
public interface ShadowComparisonService {

    ShadowComparisonDataValue compare(UUID teamId, UUID matchId);
}
