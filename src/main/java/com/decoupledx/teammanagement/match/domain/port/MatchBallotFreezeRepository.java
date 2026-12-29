package com.decoupledx.teammanagement.match.domain.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MatchBallotFreezeRepository {

    List<UUID> due(Instant now, int limit);

    boolean insert(UUID matchId, Instant frozenAt, List<MatchParticipantDataValue> roster);

    void completeFreeze(UUID matchId, Instant now);

    Optional<MatchBallotFreezeDataValue> frozenRoster(UUID teamId, UUID matchId);

    boolean proposalClosed(UUID matchId);

    void closeProposals(UUID matchId, Instant now);
}
