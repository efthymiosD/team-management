package com.decoupledx.teammanagement.team.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Admin registration of a pending member: ORCHESTRATES across the team and
 * playerprofile modules inside one transaction — the playerprofile edge
 * creates the unclaimed profile, the team module links the membership.
 */
public interface TeamRegistrationService {

    PlayerProfileInfo registerPlayer(UUID teamId, String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions);
}
