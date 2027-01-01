package com.decoupledx.teammanagement.team.adapter.api;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.domain.port.CreateTeamService;
import com.decoupledx.teammanagement.team.domain.port.ImportLockPort;
import com.decoupledx.teammanagement.team.domain.port.ImportedPlayerDataValue;
import com.decoupledx.teammanagement.team.domain.port.MemberImportOutcomeDataValue;
import com.decoupledx.teammanagement.team.domain.port.MemberImportService;
import com.decoupledx.teammanagement.team.domain.port.ProfileClaimService;
import com.decoupledx.teammanagement.team.domain.port.TeamAdministrationService;
import com.decoupledx.teammanagement.team.domain.port.TeamInviteService;
import com.decoupledx.teammanagement.team.domain.port.TeamLogoService;
import com.decoupledx.teammanagement.team.domain.port.TeamProfileManagementService;
import com.decoupledx.teammanagement.team.domain.port.TeamQueryService;
import com.decoupledx.teammanagement.team.domain.port.TeamRegistrationService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class TeamApiImpl implements TeamApi {

    private final CreateTeamService createTeamService;
    private final TeamQueryService teamQuery;
    private final TeamRegistrationService registrations;
    private final TeamLogoService logos;
    private final TeamAdministrationService administrations;
    private final TeamProfileManagementService profileManagement;
    private final TeamInviteService invites;
    private final ProfileClaimService claims;
    private final MemberImportService imports;
    private final ImportLockPort importLocks;

    @Override
    public TeamWithMembersInfo create(String name) {
        return createTeamService.create(name);
    }

    @Override
    public TeamWithMembersInfo team(UUID teamId) {
        return teamQuery.get(teamId);
    }

    @Override
    public List<UUID> rosterProfileIds(UUID teamId) {
        return teamQuery.rosterProfileIds(teamId);
    }

    @Override
    public TeamInfo joinPreview(UUID teamId) {
        return teamQuery.joinPreview(teamId);
    }

    @Override
    public TeamMemberInfo memberProfile(UUID teamId, UUID profileId) {
        return teamQuery.memberProfile(teamId, profileId);
    }

    @Override
    public List<TeamMemberPreviewInfo> memberPreviews(Collection<UUID> teamIds,
                                                      Collection<UUID> profileIds) {
        return teamQuery.memberPreviews(teamIds, profileIds);
    }

    @Override
    public TeamWithMembersInfo renameTeam(UUID teamId, String name) {
        return profileManagement.rename(teamId, name);
    }

    @Override
    public ClaimPreviewInfo claimPreview(String rawToken) {
        return claims.preview(rawToken);
    }

    @Override
    public PlayerProfileInfo claim(String rawToken) {
        return claims.claim(rawToken);
    }

    @Override
    public PlayerProfileInfo registerMember(UUID teamId, String fullName, String phone,
                                            LocalDate birthDate, String nationality,
                                            List<PreferredPosition> preferredPositions) {
        return registrations.registerPlayer(teamId, fullName, phone, birthDate, nationality,
                preferredPositions);
    }

    @Override
    public TeamMemberImportInfo importMembers(UUID teamId, List<ImportedPlayer> players,
            boolean confirmPhoneConflicts) {
        MemberImportOutcomeDataValue outcome = imports.importMembers(teamId, indexed(players),
                confirmPhoneConflicts);
        return new TeamMemberImportInfo(outcome.imported().size(), outcome.skippedCount(),
                outcome.imported().stream()
                        .map(member -> new ImportedMemberInfo(member.profileId(), member.fullName(),
                                member.claimToken()))
                        .toList());
    }

    private static List<ImportedPlayerDataValue> indexed(List<ImportedPlayer> players) {
        List<ImportedPlayerDataValue> rows = new ArrayList<>(players.size());
        for (int i = 0; i < players.size(); i++) {
            var player = players.get(i);
            rows.add(new ImportedPlayerDataValue(i + 1, player.fullName(), player.phone(),
                    player.birthDate(), player.nationality(), player.preferredPositions()));
        }
        return rows;
    }

    @Override
    public void lockImport(UUID teamId) {
        if (!importLocks.tryLock(teamId)) {
            throw new BusinessException(ErrorCode.IMPORT_IN_PROGRESS);
        }
    }

    @Override
    public PlayerProfileInfo regenerateClaimLink(UUID teamId, UUID profileId) {
        return claims.regenerateClaimLink(teamId, profileId);
    }

    @Override
    public List<TeamInfo> myTeams() {
        return teamQuery.myTeams();
    }

    @Override
    public List<TeamDirectoryInfo> myTeamsDirectory() {
        return teamQuery.myTeamsDirectory();
    }

    @Override
    public TeamInviteInfo mintInvite(UUID teamId) {
        return invites.mint(teamId);
    }

    @Override
    public void revokeInvite(UUID teamId, UUID inviteId) {
        invites.revoke(teamId, inviteId);
    }

    @Override
    public List<TeamInviteInfo> activeInvites(UUID teamId) {
        return invites.activeInvites(teamId);
    }

    @Override
    public boolean inviteActive(UUID teamId, String rawToken) {
        return invites.inviteActive(teamId, rawToken);
    }

    @Override
    public TeamMemberInfo joinByInvite(UUID teamId, String rawToken) {
        return invites.joinByInvite(teamId, rawToken);
    }

    @Override
    public TeamWithMembersInfo applyLogo(UUID teamId, String logoPath) {
        return logos.applyLogo(teamId, logoPath);
    }

    @Override
    public TeamMemberInfo promote(UUID teamId, UUID profileId) {
        return administrations.promote(teamId, profileId);
    }

    @Override
    public TeamMemberInfo demote(UUID teamId, UUID profileId) {
        return administrations.demote(teamId, profileId);
    }

    @Override
    public void removeMember(UUID teamId, UUID profileId) {
        administrations.removeMember(teamId, profileId);
    }
}
