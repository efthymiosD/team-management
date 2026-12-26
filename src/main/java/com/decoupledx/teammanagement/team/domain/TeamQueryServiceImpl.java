package com.decoupledx.teammanagement.team.domain;
import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamDirectoryInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberPreviewInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamWithMembersInfo;
import com.decoupledx.teammanagement.team.domain.port.TeamDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamQueryService;
import com.decoupledx.teammanagement.team.domain.port.TeamRepository;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class TeamQueryServiceImpl implements TeamQueryService {

    private final TeamPermissionsService permissions;
    private final TeamRepository teams;
    private final TeamMembershipRepository memberships;
    private final PlayerProfileApi players;
    private final TeamViewsService views;

    @Override
    public TeamWithMembersInfo get(UUID teamId) {
        TeamDataValue team = teams.find(teamId);
        if (team == null) {
            throw new BusinessException(ErrorCode.TEAM_NOT_FOUND);
        }
        List<TeamMembershipDataValue> members = memberships.findByTeam(teamId);
        // Membership gate: team pages are a
        // teammates-only surface — a non-member (including a removed former
        // member) gets the honest 403, never the roster.
        UUID viewerProfileId = permissions.viewerProfileIdOrNull();
        boolean viewerMember = viewerProfileId != null && members.stream()
                .anyMatch(membership -> membership.profileId().equals(viewerProfileId));
        if (!viewerMember) {
            throw new BusinessException(ErrorCode.NOT_TEAM_MEMBER);
        }
        // Batch the profile lookups — never one query per member (AGENTS.md
        Map<UUID, PlayerProfileInfo> profilesById = players.profilesByIds(
                members.stream().map(TeamMembershipDataValue::profileId).toList()).stream()
                .collect(Collectors.toMap(PlayerProfileInfo::profileId, Function.identity()));
        boolean viewerAdmin = isAdmin(members, viewerProfileId);

        // only. The birthday is visible to all teammates.
        List<TeamMemberInfo> memberInfos = members.stream()
                .sorted(Comparator
                        .comparing((TeamMembershipDataValue m) -> TeamMembershipRole.ADMIN.name().equals(m.role()) ? 0 : 1)
                        .thenComparing(TeamMembershipDataValue::joinedAt))
                .map(membership -> views.memberInfo(membership,
                        profilesById.get(membership.profileId()), viewerProfileId, viewerAdmin))
                .toList();
        return new TeamWithMembersInfo(team.id(), team.name(), team.logoPath(), team.createdAt(),
                viewerAdmin, memberInfos);
    }

    @Override
    public List<UUID> rosterProfileIds(UUID teamId) {
        return memberships.findByTeam(teamId).stream().map(TeamMembershipDataValue::profileId).toList();
    }

    @Override
    public TeamInfo joinPreview(UUID teamId) {
        TeamDataValue team = teams.find(teamId);
        if (team == null) {
            throw new BusinessException(ErrorCode.TEAM_NOT_FOUND);
        }
        return new TeamInfo(team.id(), team.name(), team.logoPath());
    }

    @Override
    public TeamMemberInfo memberProfile(UUID teamId, UUID profileId) {        TeamDataValue team = teams.find(teamId);
        if (team == null) {
            throw new BusinessException(ErrorCode.TEAM_NOT_FOUND);
        }
        List<TeamMembershipDataValue> members = memberships.findByTeam(teamId);
        UUID viewerProfileId = permissions.viewerProfileIdOrNull();
        if (viewerProfileId == null || members.stream()
                .noneMatch(membership -> membership.profileId().equals(viewerProfileId))) {
            // Member profiles are a teammates-only surface.
            throw new BusinessException(ErrorCode.NOT_TEAM_MEMBER);
        }
        TeamMembershipDataValue membership = members.stream()
                .filter(candidate -> candidate.profileId().equals(profileId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        PlayerProfileInfo profile = players.profile(profileId);
        return views.memberInfo(membership, profile, viewerProfileId,
                isAdmin(members, viewerProfileId));
    }

    @Override
    public List<TeamMemberPreviewInfo> memberPreviews(Collection<UUID> teamIds,
            Collection<UUID> profileIds) {
        if (teamIds.isEmpty() || profileIds.isEmpty()) {
            return List.of();
        }
        UUID viewer = permissions.viewerProfileIdOrNull();
        if (viewer == null) {
            return List.of();
        }
        List<UUID> visibleTeams = memberships.findByProfile(viewer).stream()
                .map(TeamMembershipDataValue::teamId).filter(teamIds::contains).toList();
        if (visibleTeams.isEmpty()) {
            return List.of();
        }
        var teammates = memberships.findByTeamsAndProfiles(visibleTeams, profileIds);
        var profiles = players.profilesByIds(teammates.stream()
                .map(TeamMembershipDataValue::profileId).distinct().toList()).stream()
                .collect(Collectors.toMap(PlayerProfileInfo::profileId, Function.identity()));
        return teammates.stream()
                .filter(member -> profiles.containsKey(member.profileId()))
                .map(member -> {
                    var profile = profiles.get(member.profileId());
                    return new TeamMemberPreviewInfo(member.teamId(), member.profileId(),
                            profile.photoPath(), profile.preferredPositions());
                }).toList();
    }

    @Override
    public List<TeamInfo> myTeams() {
        UUID viewerProfileId = permissions.viewerProfileIdOrNull();
        if (viewerProfileId == null) {
            return List.of();
        }
        List<TeamMembershipDataValue> myMemberships = memberships.findByProfile(viewerProfileId);
        Map<UUID, TeamDataValue> teamsById = teams
                .findAllByIds(myMemberships.stream().map(TeamMembershipDataValue::teamId).toList())
                .stream()
                .collect(Collectors.toMap(TeamDataValue::id, Function.identity()));
        return myMemberships.stream()
                .map(membership -> teamsById.get(membership.teamId()))
                .filter(Objects::nonNull)
                .map(team -> new TeamInfo(team.id(), team.name(), team.logoPath()))
                .toList();
    }

    @Override
    public List<TeamDirectoryInfo> myTeamsDirectory() {
        UUID viewerProfileId = permissions.viewerProfileIdOrNull();
        if (viewerProfileId == null) {
            return List.of();
        }
        // ONE membership query + ONE batched team lookup:
        // attribution + admin flags for the caller's current teams — removed
        // teams are excluded by construction (hard membership delete).
        List<TeamMembershipDataValue> myMemberships = memberships.findByProfile(viewerProfileId);
        Map<UUID, TeamDataValue> teamsById = teams
                .findAllByIds(myMemberships.stream().map(TeamMembershipDataValue::teamId).toList())
                .stream()
                .collect(Collectors.toMap(TeamDataValue::id, Function.identity()));
        return myMemberships.stream()
                .map(membership -> Map.entry(membership, teamsById.get(membership.teamId())))
                .filter(entry -> entry.getValue() != null)
                .map(entry -> new TeamDirectoryInfo(viewerProfileId, entry.getKey().teamId(),
                        entry.getValue().name(), entry.getValue().logoPath(),
                        TeamMembershipRole.ADMIN.name().equals(entry.getKey().role())))
                .toList();
    }

    private static boolean isAdmin(List<TeamMembershipDataValue> members, UUID viewerProfileId) {
        return viewerProfileId != null && members.stream()
                .anyMatch(membership -> membership.profileId().equals(viewerProfileId)
                        && TeamMembershipRole.ADMIN.name().equals(membership.role()));
    }
}
