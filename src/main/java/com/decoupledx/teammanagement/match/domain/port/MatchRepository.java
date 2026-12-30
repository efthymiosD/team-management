package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistence port for matches. The match row is the single serialization
 * point for the state machine's mutations: every mutating use case takes the
 * locking read FIRST (then guarded conditionals as belt-and-braces),
 * so a 40P01 on the guarded UPDATE is structurally impossible and is not
 * retried. The read side batch-loads snapshots — never one query per match.
 */
public interface MatchRepository {

    MatchDataValue save(MatchDataValue match);

    MatchDataValue find(UUID matchId);

    /**
     * The locking read (SELECT … FOR UPDATE) — the mutations' single
     * serialization point; re-evaluate the state machine only AFTER it.
     */
    MatchDataValue lock(UUID matchId);

    /** The team's matches, closest kick-off first. */
    List<MatchDataValue> findByTeam(UUID teamId);

    /**
     * True while the team still owns an UNRESOLVED match — status DRAFT or
     * CONFIRMED (not COMPLETED/CANCELLED), regardless of its start time.
     * The removal-safeguard question the team module asks through its
     * outbound guard port (REQ-23).
     */
    boolean hasUnresolved(UUID teamId);

    /** The given teams' matches, closest kick-off first (batched — no N+1). */
    List<MatchDataValue> findByTeams(Collection<UUID> teamIds);

    /**
     * The kick-off finalization unit: the guarded locked_at UPDATE is
     * the race decider — rowcount 1 = THIS caller finalizes and writes the
     * snapshot rows in the same tx; rowcount 0 = a parallel finalizer won and
     * its commit already happened (this UPDATE unblocked only after it), so
     * the persisted snapshot is readable — idempotent, never a 409. Only a
     * CONFIRMED match finalizes (an unconfirmed match is cancelled at
     * start and never plays). A 40P01 aborts the tx; the adapter's recovery
     * re-runs the whole idempotent finalize as its OWN unit (AGENTS.md
     * aborted-transaction rule).
     */
    void finalizeKickOff(UUID matchId, Instant lockedAt);

    /** The frozen participant snapshots, grouped per match (only rows exist). */
    Map<UUID, List<MatchParticipantDataValue>> snapshotsByMatches(Collection<UUID> matchIds);
}
