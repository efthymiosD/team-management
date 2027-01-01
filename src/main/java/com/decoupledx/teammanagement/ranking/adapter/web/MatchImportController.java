package com.decoupledx.teammanagement.ranking.adapter.web;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.ranking.adapter.api.MatchBatchImportInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.MatchBatchImportRequest;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingApi;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/// Admin batch completed-match import (FEAT-003). Pure delegation over the
/// ranking facade; the request byte bound lives in the web-layer filter (it
/// must run BEFORE the body is bound). An escaping SQL failure is wrapped as
/// the honest 500 — its detail can include private values, and the
/// transaction has already rolled back.
@RestController
@RequiredArgsConstructor
class MatchImportController {

    private final RankingApi ranking;

    @PostMapping("/api/teams/{teamId}/matches/import")
    MatchBatchImportInfo importMatches(@PathVariable UUID teamId,
            @RequestBody MatchBatchImportRequest batch) {
        try {
            return ranking.importHistoricalMatches(teamId, batch);
        } catch (DataAccessException failure) {
            throw new BusinessException(ErrorCode.IMPORT_FAILED);
        }
    }
}
