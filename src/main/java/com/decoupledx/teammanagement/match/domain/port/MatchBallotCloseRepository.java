package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MatchBallotCloseRepository {

    /// Matches whose ballot must close now (the close time, inclusive).
    List<UUID> dueCloses(Instant now, int limit);

    /// DRAFT matches at/after their start — the automatic cancel.
    List<UUID> dueAutoCancels(Instant now, int limit);

    /// Captures the close record — ALWAYS inserts or replaces (the caller
    /// holds the match row lock and deliberately creates a new close; the
    /// event-redelivery dedup lives in the listener, keyed on the event's
    /// closedAt, not here).
    void capture(UUID matchId, Instant closedAt, List<MatchRosterEntryDataValue> roster);

    Optional<MatchBallotCloseDataValue> closeRecord(UUID teamId, UUID matchId);

    boolean proposalClosed(UUID matchId);

    void closeProposals(UUID matchId, Instant now);
}
