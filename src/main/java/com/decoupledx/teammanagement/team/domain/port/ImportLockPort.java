package com.decoupledx.teammanagement.team.domain.port;

import java.util.UUID;

/// Per-team import serialization (FEAT-003 REQ-14, decision D11): only ONE
/// import (players or matches) runs at a time for a team. The adapter takes
/// a TRANSACTION-scoped advisory lock inside the CALLER'S transaction — a
/// false return means another import holds the lock and the caller surfaces
/// the honest 409; the lock releases with the surrounding transaction.
public interface ImportLockPort {

    /// True when the team's import slot was acquired for this transaction.
    boolean tryLock(UUID teamId);
}
