package com.decoupledx.teammanagement.match.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence port for matches. The match row is the single serialization
 * point for the state machine's later mutations (locking reads + guarded
 * updates live in the persistence adapter); the read side batch-loads ballots
 * and snapshots — never one query per match.
 */
public interface MatchRepository {

    MatchDataValue save(MatchDataValue match);

    MatchDataValue find(UUID matchId);

    /** The team's matches, closest kick-off first. */
    List<MatchDataValue> findByTeam(UUID teamId);

    /** Opt-in counts for the given matches (absent key = zero ballots). */
    Map<UUID, Integer> ballotCounts(Collection<UUID> matchIds);

    /** The subset of the given matches where the profile holds a ballot. */
    Set<UUID> ballotMatchIdsOf(Collection<UUID> matchIds, UUID profileId);

    /** The frozen participant snapshots, grouped per match (only rows exist). */
    Map<UUID, List<MatchParticipantDataValue>> snapshotsByMatches(Collection<UUID> matchIds);
}
