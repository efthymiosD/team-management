package com.decoupledx.teammanagement.webui;

import java.util.UUID;

/// One locked proposal chip: the snapshot name plus the per-player power the
/// payload carried for THIS viewer (null for members and power-blind views —
/// the template renders the `· NN` suffix only when present).
record ProposalChipView(UUID profileId, String name, Integer power) {
}
