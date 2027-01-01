package com.decoupledx.teammanagement.webui;

import java.util.UUID;

/// One imported player row of a successful batch (FEAT-003): the claim
/// deeplink is the FULL absolute link, rendered once; attached/skipped rows
/// carry no link (no claim code exists for them).
record ImportedPlayerView(String fullName, UUID profileId, String claimLink) {
}
