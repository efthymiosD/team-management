package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.domain.port.MatchDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchPersistenceAdapter implements MatchRepository {

    /// The unresolved statuses (MatchStatus.DRAFT/CONFIRMED — the enum stays
    /// package-private in the domain).
    private static final List<String> UNRESOLVED_STATUSES = List.of("DRAFT", "CONFIRMED");

    private final MatchJpaRepository matches;
    private final MatchParticipantSnapshotJpaRepository snapshots;
    private final TransactionRunner tx;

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
    public MatchDataValue lock(UUID matchId) {
        return matches.lockById(matchId).map(MatchEntity::toData).orElse(null);
    }

    @Override
    public List<MatchDataValue> findByTeam(UUID teamId) {
        return matches.findByTeamIdOrderByStartsAtAscIdAsc(teamId).stream()
                .map(MatchEntity::toData).toList();
    }

    @Override
    public boolean hasUnresolved(UUID teamId) {
        return matches.existsByTeamIdAndStatusIn(teamId, UNRESOLVED_STATUSES);
    }

    @Override
    public List<MatchDataValue> findByTeams(Collection<UUID> teamIds) {
        if (teamIds.isEmpty()) {
            return List.of();
        }
        return matches.findByTeamIdInOrderByStartsAtAscIdAsc(teamIds).stream()
                .map(MatchEntity::toData).toList();
    }

    @Override
    public void finalizeKickOff(UUID matchId, Instant lockedAt) {
        try {
            finalizeOnce(matchId, lockedAt);
        } catch (ConcurrencyFailureException lostRace) {
            // 40P01 aborted THIS tx (AGENTS.md aborted-transaction rule): the
            // recovery re-runs the whole idempotent finalize as its OWN unit —
            // the one place the invite-precedent retry genuinely applies.
            finalizeOnce(matchId, lockedAt);
        }
    }

    private void finalizeOnce(UUID matchId, Instant lockedAt) {
        tx.run(() -> {
            boolean winner = matches.lockKickOff(matchId, lockedAt) == 1;
            if (winner) {
                snapshots.insertFromBallots(matchId);
            }
            return null;
        });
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
