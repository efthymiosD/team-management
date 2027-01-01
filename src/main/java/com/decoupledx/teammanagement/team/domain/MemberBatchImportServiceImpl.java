package com.decoupledx.teammanagement.team.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.shared.PayloadConflictException;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.domain.port.ImportLockPort;
import com.decoupledx.teammanagement.team.domain.port.ImportedMemberDataValue;
import com.decoupledx.teammanagement.team.domain.port.ImportedPlayerDataValue;
import com.decoupledx.teammanagement.team.domain.port.MemberImportOutcomeDataValue;
import com.decoupledx.teammanagement.team.domain.port.MemberImportService;
import com.decoupledx.teammanagement.team.domain.port.PhoneConflictDataValue;
import com.decoupledx.teammanagement.team.domain.port.TeamMembershipRepository;
import com.decoupledx.teammanagement.team.domain.port.TeamQueryService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/// Batch import of pending members (FEAT-003, plan v2): phone is the
/// REQUIRED identity of an imported row. One cross-module transaction —
/// serialized per team (advisory lock, D11) — creates unclaimed profiles,
/// SKIPS phones that are already members of THIS team (REQ-13: no write,
/// no code) and ATTACHES the membership to an existing off-team profile
/// (D6: claimed or unclaimed — the existing claim link stays untouched).
/// Pre-existing off-team conflicts surface interactively (D9): a 409 with
/// the duplicates payload first; the confirmed re-submit imports.
@RequiredArgsConstructor
class MemberBatchImportServiceImpl implements MemberImportService {

    private final TeamPermissionsService permissions;
    private final TeamQueryService teamQuery;
    private final PlayerProfileApi players;
    private final TeamMembershipRepository memberships;
    private final ImportLockPort importLocks;
    private final int maxPlayers;
    private final Clock clock;
    private final TransactionRunner tx;

    @Override
    public MemberImportOutcomeDataValue importMembers(UUID teamId,
            List<ImportedPlayerDataValue> submitted, boolean confirmPhoneConflicts) {
        UUID adminProfileId = permissions.viewerProfileIdOrNull();
        return tx.run(() -> importAll(teamId, adminProfileId, submitted, confirmPhoneConflicts));
    }

    private MemberImportOutcomeDataValue importAll(UUID teamId, UUID adminProfileId,
            List<ImportedPlayerDataValue> submitted, boolean confirmPhoneConflicts) {
        if (!importLocks.tryLock(teamId)) {
            throw new BusinessException(ErrorCode.IMPORT_IN_PROGRESS);
        }
        permissions.requireAdmin(teamId, adminProfileId);
        List<ImportedPlayerDataValue> roster = MemberImportRules.assertBatch(submitted, maxPlayers);
        Set<UUID> memberIds = teamQuery.get(teamId).members().stream()
                .map(TeamMemberInfo::profileId)
                .collect(Collectors.toSet());
        Map<String, PlayerProfileInfo> phoneMatches =
                players.profilesByPhones(roster.stream()
                        .map(ImportedPlayerDataValue::phone)
                        .distinct()
                        .toList());
        if (!confirmPhoneConflicts) {
            List<PhoneConflictDataValue> conflicts =
                    phoneConflicts(memberIds, roster, phoneMatches);
            if (!conflicts.isEmpty()) {
                throw new PayloadConflictException(ErrorCode.IMPORT_PHONE_CONFLICT,
                        Map.of("phoneConflicts", conflicts));
            }
        }
        return apply(teamId, memberIds, roster, phoneMatches);
    }

    /// The D9 duplicates payload: off-team profile matches (normalized
    /// phone + the other team's name + the claimed flag — no names/PII
    /// beyond the submitted phones). Same-team matches are NOT conflicts.
    private List<PhoneConflictDataValue> phoneConflicts(Set<UUID> memberIds,
            List<ImportedPlayerDataValue> roster, Map<String, PlayerProfileInfo> phoneMatches) {
        Map<String, PhoneConflictDataValue> conflicts = new LinkedHashMap<>();
        for (var entry : roster) {
            PlayerProfileInfo match = phoneMatches.get(entry.phone());
            if (match == null || memberIds.contains(match.profileId())) {
                continue;
            }
            conflicts.computeIfAbsent(entry.phone(),
                    phone -> new PhoneConflictDataValue(phone,
                            otherTeamName(match.profileId()), match.accountId() != null));
        }
        return List.copyOf(conflicts.values());
    }

    /// The conflicting profile's team name (the FIRST team it belongs to;
    /// a profile with no membership yet has none to name).
    private String otherTeamName(UUID profileId) {
        return memberships.findByProfile(profileId).stream()
                .map(membership -> teamQuery.get(membership.teamId()).name())
                .findFirst()
                .orElse(null);
    }

    private MemberImportOutcomeDataValue apply(UUID teamId, Set<UUID> memberIds,
            List<ImportedPlayerDataValue> roster, Map<String, PlayerProfileInfo> phoneMatches) {
        List<ImportedMemberDataValue> imported = new ArrayList<>(roster.size());
        Set<String> seenPhones = new LinkedHashSet<>();
        int skipped = 0;
        for (var entry : roster) {
            String phone = entry.phone();
            if (!seenPhones.add(phone)) {
                // Intra-batch duplicate phone (REQ-13): the first occurrence
                // imports, later ones skip — name is not identity.
                skipped++;
                continue;
            }
            PlayerProfileInfo existing = phoneMatches.get(phone);
            if (existing != null && memberIds.contains(existing.profileId())) {
                // Team-scoped skip (REQ-13): no write, no code; the existing
                // member's claim link stays the one active one.
                skipped++;
                continue;
            }
            if (existing != null) {
                // Cross-team attach (D6): membership ONLY on the existing
                // profile — no new profile, no code, no claim-token rewrite.
                memberships.save(TeamMembership
                        .create(teamId, existing.profileId(), TeamMembershipRole.PLAYER,
                                clock.instant())
                        .toData());
                imported.add(new ImportedMemberDataValue(existing.profileId(),
                        existing.fullName(), null));
                continue;
            }
            PlayerProfileInfo profile = players.registerUnclaimedProfile(entry.fullName(),
                    phone, entry.birthDate(), entry.nationality(), entry.preferredPositions());
            memberships.save(TeamMembership
                    .create(teamId, profile.profileId(), TeamMembershipRole.PLAYER,
                            clock.instant())
                    .toData());
            imported.add(new ImportedMemberDataValue(profile.profileId(), profile.fullName(),
                    profile.claimToken()));
        }
        return new MemberImportOutcomeDataValue(imported, skipped);
    }
}
