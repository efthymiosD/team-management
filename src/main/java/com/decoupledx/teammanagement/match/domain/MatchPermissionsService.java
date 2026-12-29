package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamDirectoryInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamWithMembersInfo;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * The match module's acting-viewer gate, resolved INSIDE feature-domain code
 * (ADR-0002) through the team module's gated {@code team()} view — the one
 * sanctioned cross-module edge, no new team-API surface: an unknown team is
 * TEAM_NOT_FOUND (404), a non-member NOT_TEAM_MEMBER (403), and the admin
 * state is domain fact (never a JWT role).
 */
@RequiredArgsConstructor
class MatchPermissionsService {

    private final TeamApi teams;

    /** Admin gate for match management; returns the acting profile id. */
    UUID requireMatchAdmin(UUID teamId) {
        return mine(requireAdminTeam(teamId)).profileId();
    }

    TeamWithMembersInfo requireAdminTeam(UUID teamId) {
        TeamWithMembersInfo team = teams.team(teamId);
        if (!team.viewerIsAdmin()) {
            throw new BusinessException(ErrorCode.NOT_TEAM_ADMIN);
        }
        return team;
    }

    /** Member gate for match reads; returns the acting profile id. */
    UUID requireMatchMember(UUID teamId) {
        return mine(teams.team(teamId)).profileId();
    }

    /**
     * The acting viewer's current teams with attribution + admin flags — ONE
     * batched query (the sanctioned me-variant edge).
     */
    List<TeamDirectoryInfo> myTeamsDirectory() {
        return teams.myTeamsDirectory();
    }

    TeamMemberInfo mine(TeamWithMembersInfo team) {
        return team.members().stream()
                .filter(TeamMemberInfo::mine)
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_TEAM_MEMBER));
    }
}
