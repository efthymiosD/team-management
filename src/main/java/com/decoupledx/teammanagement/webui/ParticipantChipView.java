package com.decoupledx.teammanagement.webui;

import java.util.UUID;

record ParticipantChipView(UUID profileId, String fullName, boolean profileAvailable,
        String photoPath, String positions) {
}
