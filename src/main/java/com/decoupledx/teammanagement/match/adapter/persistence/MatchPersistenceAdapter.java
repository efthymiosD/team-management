package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchPersistenceAdapter implements MatchRepository {

    private final MatchJpaRepository matches;
    private final MatchBallotJpaRepository ballots;
    private final MatchParticipantSnapshotJpaRepository snapshots;

    @Override
    public MatchDataValue save(MatchDataValue match) {
        MatchEntity entity = matches.findById(match.id())
                .orElseGet(() -> new MatchEntity(match));
        entity.syncFrom(match);
        return matches.saveAndFlush(entity).toData();
    }

    @Override
    public MatchDataValue find(UUID matchId) {
        return matches.findById(matchId).map(MatchEntity::toData).orElse(null);
    }

    @Override
    public List<MatchDataValue> findByTeam(UUID teamId) {
        return matches.findByTeamIdOrderByStartsAtAscIdAsc(teamId).stream()
                .map(MatchEntity::toData).toList();
    }

    @Override
    public Map<UUID, Integer> ballotCounts(Collection<UUID> matchIds) {
        if (matchIds.isEmpty()) {
            return Map.of();
        }
        return ballots.countsByMatch(matchIds).stream()
                .collect(Collectors.toMap(MatchBallotCountView::getMatchId,
                        row -> Math.toIntExact(row.getTotal())));
    }

    @Override
    public Set<UUID> ballotMatchIdsOf(Collection<UUID> matchIds, UUID profileId) {
        if (matchIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(ballots.matchIdsWithBallot(matchIds, profileId));
    }

    @Override
    public Map<UUID, List<MatchParticipantDataValue>> snapshotsByMatches(
            Collection<UUID> matchIds) {
        if (matchIds.isEmpty()) {
            return Map.of();
        }
        return snapshots.findByMatchIdInOrderByVotedAtAscProfileIdAsc(matchIds).stream()
                .collect(Collectors.groupingBy(MatchParticipantSnapshotEntity::getMatchId,
                        Collectors.mapping(MatchParticipantSnapshotEntity::toData,
                                Collectors.toList())));
    }
}
