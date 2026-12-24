package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipDataValue;
import java.util.UUID;

/**
 * The domain's member-view factory: maps the membership fact + the
 * playerprofile brief into the adapter/api shape. The profile VIEWS
 * (PlayerProfileInfo) are playerprofile's — built there.
 */
class TeamViewsService {

    /**
     * A member as seen by a viewer: the phone number is the caller's privacy
     * decision (admins see everyone's, members their own — others get null);
     * the birthday is visible to all teammates. {@code mine} marks the
     * viewer's own row.
     */
    TeamMemberInfo memberInfo(TeamMembershipDataValue membership, PlayerProfileInfo profile,
            UUID viewerProfileId, boolean viewerIsAdmin) {
        boolean own = membership.profileId().equals(viewerProfileId);
        String phone = viewerIsAdmin || own ? profile.phone() : null;
        return new TeamMemberInfo(profile.profileId(), profile.fullName(), phone,
                profile.birthDate(), profile.nationality(), profile.preferredPositions(),
                profile.photoPath(),
                TeamMembershipRole.ADMIN.name().equals(membership.role()),
                profile.accountId() != null, own, viewerIsAdmin);
    }
}
