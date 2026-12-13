package com.decoupledx.teammanagement.match.adapter.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MatchBallotJpaRepository extends JpaRepository<MatchBallotEntity, MatchBallotPk> {

    @Query("""
            select b.matchId as matchId, count(b) as total
            from MatchBallotEntity b
            where b.matchId in :matchIds
            group by b.matchId
            """)
    List<MatchBallotCountView> countsByMatch(@Param("matchIds") Collection<UUID> matchIds);

    @Query("""
            select b.matchId
            from MatchBallotEntity b
            where b.matchId in :matchIds and b.profileId = :profileId
            """)
    List<UUID> matchIdsWithBallot(@Param("matchIds") Collection<UUID> matchIds,
            @Param("profileId") UUID profileId);

    long deleteByMatchIdAndProfileId(UUID matchId, UUID profileId);
}
