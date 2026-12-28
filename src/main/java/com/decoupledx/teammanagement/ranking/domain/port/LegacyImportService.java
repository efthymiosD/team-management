package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

public interface LegacyImportService {
    LegacyImportOutcomeDataValue importHistory(UUID teamId);
}
