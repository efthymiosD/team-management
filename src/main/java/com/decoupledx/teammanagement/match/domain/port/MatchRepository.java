package com.decoupledx.teammanagement.match.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistence port for matches. The match row is the single serialization
 * point for the state machine's mutations: every mutating use case takes the
 * locking read FIRST (then guarded conditionals as belt-and-braces — plan §4),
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
     * Guarded de-confirm (D7/D-P05): nulls the confirmation columns iff they
     * are set — runs in the SAME tx as the retraction that de-confirms.
     */
    void deConfirm(UUID matchId);

    /** The frozen participant snapshots, grouped per match (only rows exist). */
    Map<UUID, List<MatchParticipantDataValue>> snapshotsByMatches(Collection<UUID> matchIds);
}
