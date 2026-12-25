package com.decoupledx.teammanagement.team.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.util.List;
import java.util.UUID;

public record TeamMemberPreviewInfo(UUID teamId, UUID profileId, String photoPath,
        List<PreferredPosition> preferredPositions) {
}
