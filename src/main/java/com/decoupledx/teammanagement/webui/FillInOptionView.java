package com.decoupledx.teammanagement.webui;

import java.util.UUID;

/// One fill-in candidate: a current teammate who has NOT voted (pending
/// members included — the domain re-validates the roster honestly).
record FillInOptionView(UUID profileId, String fullName) {
}
