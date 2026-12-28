package com.decoupledx.teammanagement.ranking.domain.port;

import java.util.UUID;

public interface LegacyImportRepository {
    UUID importedTeam(String datasetId, String mappingVersion);

    boolean reserve(String datasetId, String mappingVersion, UUID teamId);
}
