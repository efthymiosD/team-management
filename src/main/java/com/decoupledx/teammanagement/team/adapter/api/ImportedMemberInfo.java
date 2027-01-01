package com.decoupledx.teammanagement.team.adapter.api;

import java.util.UUID;

/// One imported member of a successful batch import (FEAT-003): the raw
/// `claimCode` appears EXACTLY ONCE — only on NEWLY created profiles
/// (ADR-0003); cross-team attached rows carry null (their existing claim
/// link, if any, stays untouched); a reroll rides the existing
/// regenerateClaimLink machinery.
public record ImportedMemberInfo(UUID profileId, String fullName, String claimCode) {
}
