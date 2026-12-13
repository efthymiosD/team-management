package com.decoupledx.teammanagement.match.adapter.persistence;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface MatchParticipantSnapshotJpaRepository
        extends JpaRepository<MatchParticipantSnapshotEntity, MatchParticipantSnapshotPk> {

    List<MatchParticipantSnapshotEntity> findByMatchIdInOrderByVotedAtAscProfileIdAsc(
            Collection<UUID> matchIds);
}
