package com.decoupledx.teammanagement.ranking.adapter.web;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.ranking.domain.port.LegacyImportService;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class LegacyImportController {

    private final LegacyImportService imports;

    @PostMapping("/api/teams/{teamId}/legacy-import")
    LegacyImportResponse importHistory(@PathVariable UUID teamId) {
        try {
            var outcome = imports.importHistory(teamId);
            return new LegacyImportResponse(outcome.importedPlayers(), outcome.importedResults());
        } catch (DataAccessException failure) {
            // SQL failure detail can include private source values; the transaction has already rolled back.
            throw new BusinessException(ErrorCode.LEGACY_IMPORT_FAILED);
        }
    }
}
