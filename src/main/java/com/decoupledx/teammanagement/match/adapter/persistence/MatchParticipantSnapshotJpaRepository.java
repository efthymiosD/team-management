package com.decoupledx.teammanagement.match.adapter.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MatchParticipantSnapshotJpaRepository
        extends JpaRepository<MatchParticipantSnapshotEntity, MatchParticipantSnapshotPk> {

    List<MatchParticipantSnapshotEntity> findByMatchIdInOrderByVotedAtAscProfileIdAsc(
            Collection<UUID> matchIds);

    /**
     * The roster-name join (plan §6): ONE statement inserts a snapshot row
     * per ballot — the profile's full_name AT LOCK TIME, voted_at preserved
     * (D-P03/D-P13). The player_profiles seam is a deliberate same-schema
     * join: no team-module API offers batched names (the plan rejected adding
     * one); removed members' claimed profiles survive, so their names resolve,
     * and a hard-deleted unclaimed profile's ballots cascade away with it.
     */
    @Modifying
    @Query(value = "insert into match_participant_snapshots "
            + "(match_id, profile_id, full_name, voted_at) "
            + "select b.match_id, b.profile_id, p.full_name, b.voted_at "
            + "from match_ballots b join player_profiles p on p.id = b.profile_id "
            + "where b.match_id = :matchId", nativeQuery = true)
    int insertFromBallots(@Param("matchId") UUID matchId);
}
