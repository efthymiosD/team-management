package com.decoupledx.teammanagement.ranking.adapter.persistence;

import com.decoupledx.teammanagement.ranking.domain.port.LegacyImportRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LegacyImportPersistenceAdapter implements LegacyImportRepository {

    private final JdbcTemplate jdbc;

    @Override
    public UUID importedTeam(String datasetId, String mappingVersion) {
        return jdbc.query("SELECT team_id FROM legacy_imports WHERE dataset_id = ? AND mapping_version = ?",
                rs -> rs.next() ? rs.getObject("team_id", UUID.class) : null, datasetId, mappingVersion);
    }

    @Override
    public boolean reserve(String datasetId, String mappingVersion, UUID teamId) {
        return jdbc.update("""
                INSERT INTO legacy_imports (dataset_id, mapping_version, team_id) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, datasetId, mappingVersion, teamId) == 1;
    }
}
