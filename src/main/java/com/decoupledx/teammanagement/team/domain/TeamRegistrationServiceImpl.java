package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamRegistrationService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * Admin registration of a pending member ORCHESTRATES across the two
 * modules inside ONE transaction (ambient participation): the playerprofile
 * edge creates the unclaimed profile (the raw claim token exists exactly
 * ONCE, in the returned view — ADR-0003), the team module adds the
 * membership. No orphan profiles, no distributed tx.
 */
@RequiredArgsConstructor
class TeamRegistrationServiceImpl implements TeamRegistrationService {

    private final TeamPermissionsService permissions;
    private final PlayerProfileApi players;
    private final TeamMembershipRepository memberships;
    private final Clock clock;
    private final TransactionRunner tx;

    @Override
    public PlayerProfileInfo registerPlayer(UUID teamId, String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions) {
        UUID adminProfileId = permissions.viewerProfileIdOrNull();
        return tx.run(() -> {
            permissions.requireAdmin(teamId, adminProfileId);
            PlayerProfileInfo created = players.registerUnclaimedProfile(fullName, phone,
                    birthDate, nationality, preferredPositions);
            memberships.save(TeamMembership
                    .create(teamId, created.profileId(), TeamMembershipRole.PLAYER,
                            clock.instant())
                    .toData());
            return created;
        });
    }
}
