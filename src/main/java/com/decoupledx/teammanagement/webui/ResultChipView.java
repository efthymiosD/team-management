package com.decoupledx.teammanagement.webui;

import java.util.UUID;

/// One result-board chip: the participant/member id + display name. Side
/// chips carry the in-place replace affordance (the ⤨ button) in the
/// template; pool chips are plain.
record ResultChipView(UUID profileId, String name) {
}
