package com.decoupledx.teammanagement.match.domain.port;

import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import java.util.List;
import java.util.UUID;

/// The team-admin match lifecycle use cases. "me"-scoped, admin-gated INSIDE
/// the domain (ADR-0002); every mutation serializes on the match row's
/// locking read and re-evaluates the state machine post-lock, so the
/// returned view is always the post-change state.
public interface MatchAdministrationService {

    /// Manual confirmation. BEFORE the close time the ballot must be
    /// SOFT\_LOCKED — confirming closes it early (capture + close event).
    /// AFTER the close time the fill-in flow applies: the payload's
    /// additional members (non-voting teammates) and guests extend the
    /// captured roster until it equals exactly one active preset (no close
    /// event — the confirmed roster is the reporting fallback). An already
    /// confirmed match rejects with 409.
    MatchInfo confirm(UUID teamId, UUID matchId, List<UUID> additionalMembers, Integer guests);

    /// Admin cancel before start; the ballot closes immediately.
    MatchInfo cancel(UUID teamId, UUID matchId);

    /// Replaces a rostered member of a CONFIRMED match (a resignation):
    /// match and ballot states stay unchanged; the close record is
    /// re-captured and the close event re-published (the proposal retrigger).
    /// `inProfileId` NULL replaces the member with one guest.
    MatchInfo replaceRosterMember(UUID teamId, UUID matchId, UUID outProfileId, UUID inProfileId);
}
