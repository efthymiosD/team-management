package com.decoupledx.teammanagement.team.adapter.web;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberImportInfo;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin batch player import (FEAT-003). Pure delegation over the team
 * facade; the request byte bound lives in the web-layer filter (it must run
 * BEFORE the body is bound). An escaping SQL failure is wrapped as the
 * honest 500 — its detail can include private values, and the transaction
 * has already rolled back.
 */
@RestController
@RequiredArgsConstructor
class MemberImportController {

    private final TeamApi teams;

    @PostMapping("/api/teams/{teamId}/members/import")
    TeamMemberImportInfo importMembers(@PathVariable UUID teamId,
            @RequestBody MemberImportPayload payload) {
        try {
            return teams.importMembers(teamId,
                    payload.players() == null ? List.of() : payload.players(),
                    payload.confirmPhoneConflicts());
        } catch (DataAccessException failure) {
            throw new BusinessException(ErrorCode.IMPORT_FAILED);
        }
    }
}
