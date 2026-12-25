package com.decoupledx.teammanagement.match.adapter.persistence;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class MatchBallotPersistenceAdapter implements MatchBallotRepository {

    private final MatchBallotJpaRepository ballots;
    private final JdbcClient jdbc;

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
    public Map<UUID, List<MatchParticipantDataValue>> liveRosters(Collection<UUID> matchIds) {
        if (matchIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                SELECT b.match_id, b.profile_id, p.full_name, b.voted_at
                FROM match_ballots b
                LEFT JOIN player_profiles p ON p.id = b.profile_id
                WHERE b.match_id IN (:ids)
                ORDER BY b.voted_at, b.profile_id
                """).param("ids", matchIds)
                .query((rs, _) -> Map.entry(rs.getObject("match_id", UUID.class),
                        new MatchParticipantDataValue(rs.getObject("profile_id", UUID.class),
                                rs.getString("full_name"), rs.getTimestamp("voted_at").toInstant())))
                .list().stream().collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toUnmodifiableList())));
    }

    @Override
    public Set<UUID> ballotMatchIdsOf(Collection<UUID> matchIds, UUID profileId) {
        if (matchIds.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(ballots.matchIdsWithBallot(matchIds, profileId));
    }

    @Override
    public void record(UUID matchId, UUID profileId, Instant votedAt) {
        try {
            ballots.saveAndFlush(new MatchBallotEntity(matchId, profileId, votedAt));
        } catch (DataIntegrityViolationException conflict) {
            // match_ballots PK (23P01): the parallel identical opt-in won —
            // the honest duplicate-ballot conflict. The aborted tx ends HERE
            // (AGENTS.md aborted-transaction rule: nothing may follow).
            throw new BusinessException(ErrorCode.BALLOT_ALREADY_RECORDED);
        } catch (ConcurrencyFailureException deadlock) {
            // 40P01: the same row race, the same honest 409 (both constraint
            // races translate, per AGENTS.md).
            throw new BusinessException(ErrorCode.BALLOT_ALREADY_RECORDED);
        }
    }

    @Override
    public boolean remove(UUID matchId, UUID profileId) {
        return ballots.deleteByMatchIdAndProfileId(matchId, profileId) > 0;
    }
}
