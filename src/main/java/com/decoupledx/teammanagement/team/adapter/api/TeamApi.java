package com.decoupledx.teammanagement.team.adapter.api;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/// Facade over the team module's use-case and query ports — the only bean
/// other modules (incl. the webui) use for this module. All mutating methods
/// are "me"-scoped or admin-gated INSIDE the domain (ADR-0002).
public interface TeamApi {

    TeamWithMembersInfo create(String name);

    TeamWithMembersInfo team(UUID teamId);

    /// Trusted membership read for after-commit projections without a request viewer.
    List<UUID> rosterProfileIds(UUID teamId);

    /// The join page's identity hero (name + logo, no roster) — NOT gated.
    TeamInfo joinPreview(UUID teamId);

    /// One member's profile in a team context (the member-profile page).
    TeamMemberInfo memberProfile(UUID teamId, UUID profileId);

    /// Preview fields for current members of the viewer's teams.
    List<TeamMemberPreviewInfo> memberPreviews(Collection<UUID> teamIds, Collection<UUID> profileIds);

    List<TeamInfo> myTeams();

    /// The acting viewer's CURRENT teams with attribution + admin flags (one
    /// batched query; removed teams excluded) — the matches aggregate's
    /// membership surface.
    List<TeamDirectoryInfo> myTeamsDirectory();

    /// Admin-only: mints a fresh ONE-TIME join invite (raw token included).
    TeamInviteInfo mintInvite(UUID teamId);

    /// Admin-only: revokes an outstanding (unused) invite.
    void revokeInvite(UUID teamId, UUID inviteId);

    /// Admin-only: the team's active (unused) invites — no raw tokens.
    List<TeamInviteInfo> activeInvites(UUID teamId);

    /// Cheap liveness check for the join page's hero.
    boolean inviteActive(UUID teamId, String rawToken);

    /// Joins the acting account through a one-time invite (as PLAYER): the
    /// token is consumed atomically — a link works for exactly one player.
    TeamMemberInfo joinByInvite(UUID teamId, String rawToken);

    /// The claim page's preview: the pending profile + its team identity.
    ClaimPreviewInfo claimPreview(String rawToken);

    /// Claims the pending profile for the acting account (single use).
    PlayerProfileInfo claim(String rawToken);

    /// Admin-only: registers a PENDING member (no e-mail; phone required).
    PlayerProfileInfo registerMember(UUID teamId, String fullName, String phone,
            LocalDate birthDate, String nationality,
            List<PreferredPosition> preferredPositions);

    /// Admin-only batch import (FEAT-003, plan v2): phone is the REQUIRED
    /// identity of a row — same-team duplicates SKIP, off-team existing
    /// profiles ATTACH (no claim code), new players become ordinary members
    /// with UNCLAIMED profiles in ONE all-or-nothing, per-team-serialized
    /// transaction. A pre-existing off-team conflict surfaces as the
    /// interactive 409 unless `confirmPhoneConflicts` confirms it; raw claim
    /// codes ride the response exactly once, only for new profiles (ADR-0003).
    TeamMemberImportInfo importMembers(UUID teamId, List<ImportedPlayer> players,
            boolean confirmPhoneConflicts);

    /// INTERNAL seam for the ranking module's match import (REQ-14/D11):
    /// takes the team's per-import lock INSIDE the caller's transaction —
    /// a held lock means another import (players or matches) is running
    /// and the caller surfaces the honest 409 IMPORT_IN_PROGRESS.
    void lockImport(UUID teamId);

    /// Admin-only: mints a FRESH claim link for a PENDING member — replacing
    /// the previous one (one active link per pending member). The RAW token
    /// rides the returned info once (ADR-0003).
    PlayerProfileInfo regenerateClaimLink(UUID teamId, UUID profileId);

    /// Admin-only: renames the team.
    TeamWithMembersInfo renameTeam(UUID teamId, String name);

    /// Admin-only: replaces the team logo (web path under /uploads).
    TeamWithMembersInfo applyLogo(UUID teamId, String logoPath);

    /// Admin-only: promotes a member to team administrator.
    TeamMemberInfo promote(UUID teamId, UUID profileId);

    /// Admin-only: demotes a team administrator (last admin protected).
    TeamMemberInfo demote(UUID teamId, UUID profileId);

    /// Admin-only: removes a member from the team (last admin protected).
    void removeMember(UUID teamId, UUID profileId);
}
