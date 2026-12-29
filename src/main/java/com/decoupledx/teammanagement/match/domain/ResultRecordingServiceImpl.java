package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.event.DomainEventPublisher;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultDeleted;
import com.decoupledx.teammanagement.match.adapter.api.ResultEdited;
import com.decoupledx.teammanagement.match.adapter.api.ResultRecorded;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotFreezeRepository;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import com.decoupledx.teammanagement.match.domain.port.ResultRecordingService;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ResultRecordingServiceImpl implements ResultRecordingService {

    private final MatchPermissionsService permissions;
    private final MatchQueryService query;
    private final SeasonApi seasons;
    private final MatchResultRepository results;
    private final RatingFactsRepository facts;
    private final MatchBallotFreezeRepository freezes;
    private final DomainEventPublisher events;
    private final TransactionRunner tx;
    private final Clock clock;

    @Override
    public MatchResultDataValue record(UUID teamId, UUID matchId, int scoreA, int scoreB,
            List<UUID> sideA, List<UUID> sideB) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            facts.lockRevision();
            MatchInfo match = query.detail(teamId, matchId);
            List<MatchParticipantInfo> snapshot = match.participants();
            if (snapshot == null) {
                throw new BusinessException(ErrorCode.MATCH_KICKED_OFF);
            }
            var lineup = ResultLineup.fromFrozenRoster(snapshot, sideA, sideB);
            SeasonInfo season = seasons.lockOpenSeasonForTeam(teamId);
            if (results.findByMatch(matchId).isPresent()) {
                throw new BusinessException(ErrorCode.RESULT_ALREADY_RECORDED);
            }
            MatchResult aggregate = MatchResult.record(matchId, teamId, season.seasonId(),
                    scoreA, scoreB, lineup, admin, clock.instant());
            freezes.closeProposals(matchId, clock.instant());
            MatchResultDataValue saved = results.saveAppResult(GuestSlots.balanceAppResult(aggregate.toData()),
                    match.startsAt());
            facts.advanceRevision();
            events.publish(new ResultRecorded(saved.id(), saved.teamId(), saved.seasonId(),
                    saved.matchId(), saved.datasetId(), saved.sourceRow(), admin,
                    saved.createdAt()));
            return saved;
        });
    }

    @Override
    public MatchResultDataValue edit(UUID teamId, UUID matchId, int scoreA, int scoreB,
            long version) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            facts.lockRevision();
            seasons.lockOpenSeasonForTeam(teamId);
            MatchResultDataValue existing = existing(teamId, matchId);
            MatchResult aggregate = MatchResult.from(existing);
            aggregate.editScores(scoreA, scoreB, admin, clock.instant());
            MatchResultDataValue updated = results.editScores(existing.id(), scoreA, scoreB,
                    admin, clock.instant(), version);
            if (updated == null) {
                throw new BusinessException(ErrorCode.RESULT_EDIT_CONFLICT);
            }
            facts.advanceRevision();
            events.publish(new ResultEdited(updated.id(), updated.teamId(), updated.seasonId(),
                    updated.matchId(), updated.datasetId(), updated.sourceRow(), admin,
                    updated.updatedAt()));
            return GuestSlots.balanceAppResult(updated);
        });
    }

    @Override
    public MatchResultDataValue delete(UUID teamId, UUID matchId) {
        UUID admin = permissions.requireMatchAdmin(teamId);
        return tx.run(() -> {
            facts.lockRevision();
            seasons.lockOpenSeasonForTeam(teamId);
            MatchResultDataValue existing = existing(teamId, matchId);
            freezes.closeProposals(matchId, existing.createdAt());
            results.delete(existing.id());
            facts.advanceRevision();
            events.publish(new ResultDeleted(existing.id(), existing.teamId(), existing.seasonId(),
                    existing.matchId(), existing.datasetId(), existing.sourceRow(), admin,
                    existing.updatedAt()));
            return existing;
        });
    }

    @Override
    public MatchResultDataValue byMatch(UUID teamId, UUID matchId) {
        permissions.requireMatchMember(teamId);
        return tx.runReadOnly(() -> results.findByMatch(matchId)
                .filter(result -> result.teamId().equals(teamId))
                .map(GuestSlots::balanceAppResult))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));
    }

    private MatchResultDataValue existing(UUID teamId, UUID matchId) {
        return results.findByMatch(matchId)
                .filter(result -> result.teamId().equals(teamId))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESULT_NOT_FOUND));
    }
}
