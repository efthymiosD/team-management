package com.decoupledx.teammanagement.team.adapter.api;

import java.util.UUID;

/// The team module's OUTBOUND question ("does this team still own an
/// unresolved match?") asked by the removal use case (REQ-23). It lives in
/// the module's exported api package so the MATCH module's logic-free
/// adapter can implement it — the dependency direction stays match → team
/// (the already-sanctioned edge) and no Modulith cycle forms.
/// Unresolved = a match with status DRAFT or CONFIRMED (not
/// COMPLETED/CANCELLED), regardless of its start time.
public interface UnresolvedMatchGuard {

    boolean hasUnresolved(UUID teamId);
}
