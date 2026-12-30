package com.decoupledx.teammanagement.match.adapter.persistence;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MatchJpaRepository extends JpaRepository<MatchEntity, UUID> {

    List<MatchEntity> findByTeamIdOrderByStartsAtAscIdAsc(UUID teamId);

    List<MatchEntity> findByTeamIdInOrderByStartsAtAscIdAsc(Collection<UUID> teamIds);

    boolean existsByTeamIdAndStatusIn(UUID teamId, Collection<String> statuses);

    /** The mutations' serialization point: row lock taken FIRST. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MatchEntity m where m.id = :matchId")
    Optional<MatchEntity> lockById(@Param("matchId") UUID matchId);

    /** The finalization race decider: the FIRST caller locks kick-off —
     *  confirmed matches only (an unconfirmed match cancels at start). */
    @Modifying
    @Query("update MatchEntity m set m.lockedAt = :lockedAt "
            + "where m.id = :matchId and m.lockedAt is null and m.status = 'CONFIRMED'")
    int lockKickOff(@Param("matchId") UUID matchId, @Param("lockedAt") Instant lockedAt);
}
