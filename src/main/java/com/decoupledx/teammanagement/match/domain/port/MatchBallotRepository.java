package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence port for the ballots of a match: batched reads for the views
 * and the INSERT/DELETE write semantics — the (match, profile) PK is
 * the duplicate-ballot guard, so insert races surface as the honest
 * BALLOT_ALREADY_RECORDED conflict.
 */
public interface MatchBallotRepository {

    /** Opt-in counts for the given matches (absent key = zero ballots). */
    Map<UUID, Integer> ballotCounts(Collection<UUID> matchIds);

    Map<UUID, List<MatchParticipantDataValue>> liveRosters(Collection<UUID> matchIds);

    /** The subset of the given matches where the profile holds a ballot. */
    Set<UUID> ballotMatchIdsOf(Collection<UUID> matchIds, UUID profileId);

    void record(UUID matchId, UUID profileId, Instant votedAt);

    /** Removes the ballot; false when the profile holds none (409 NO_BALLOT_RECORDED). */
    boolean remove(UUID matchId, UUID profileId);
}
