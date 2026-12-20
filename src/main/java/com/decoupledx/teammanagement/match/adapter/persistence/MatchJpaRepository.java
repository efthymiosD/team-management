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

    /** The mutations' serialization point (plan §4): row lock taken FIRST. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MatchEntity m where m.id = :matchId")
    Optional<MatchEntity> lockById(@Param("matchId") UUID matchId);

    /** Guarded de-confirm (D7/D-P05): only a confirmed row loses its columns. */
    @Modifying
    @Query("update MatchEntity m set m.confirmedAt = null, m.confirmationSource = null "
            + "where m.id = :matchId and m.confirmedAt is not null")
    int deConfirm(@Param("matchId") UUID matchId);

    /** The finalization race decider (D-P02): the FIRST caller locks kick-off. */
    @Modifying
    @Query("update MatchEntity m set m.lockedAt = :lockedAt "
            + "where m.id = :matchId and m.lockedAt is null")
    int lockKickOff(@Param("matchId") UUID matchId, @Param("lockedAt") Instant lockedAt);
}
