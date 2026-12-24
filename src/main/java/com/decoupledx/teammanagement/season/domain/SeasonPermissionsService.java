package com.decoupledx.teammanagement.season.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamWithMembersInfo;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * The season module's acting-viewer gate, resolved through the team
 * module's gated {@code team()} view — the one sanctioned cross-module
 * edge: an unknown team is TEAM_NOT_FOUND (404), a non-member
 * NOT_TEAM_MEMBER (403), the admin state is domain fact.
 */
@RequiredArgsConstructor
class SeasonPermissionsService {

    private final TeamApi teams;

    /** Admin gate for season management; returns the acting profile id. */
    UUID requireSeasonAdmin(UUID teamId) {
        TeamWithMembersInfo team = teams.team(teamId);
        if (!team.viewerIsAdmin()) {
            throw new BusinessException(ErrorCode.NOT_TEAM_ADMIN);
        }
        return mine(team).profileId();
    }

    /** Member gate for season reads. */
    UUID requireSeasonMember(UUID teamId) {
        return mine(teams.team(teamId)).profileId();
    }

    private TeamMemberInfo mine(TeamWithMembersInfo team) {
        return team.members().stream()
                .filter(TeamMemberInfo::mine)
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_TEAM_MEMBER));
    }
}
