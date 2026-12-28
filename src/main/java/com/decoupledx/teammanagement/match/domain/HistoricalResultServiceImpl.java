package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultService;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class HistoricalResultServiceImpl implements HistoricalResultService {

    private final SeasonApi seasons;
    private final MatchResultRepository results;
    private final RatingFactsRepository facts;
    private final Clock clock;

    @Override
    public UUID insert(UUID teamId, UUID actorId, String datasetId, List<HistoricalResultDataValue> rows) {
        facts.lockRevision();
        var season = seasons.lockOpenSeasonForTeam(teamId);
        if (season.sequence() != 1) {
            throw new BusinessException(ErrorCode.LEGACY_IMPORT_CONFLICT);
        }
        UUID seasonId = season.seasonId();
        Instant now = clock.instant();
        for (var row : rows) {
            var result = MatchResult.imported(teamId, seasonId, datasetId, row.sourceRow(), row.scoreA(),
                    row.scoreB(), row.sides(), actorId, now).toData().withGuests(row.guestsA(), row.guestsB());
            var time = HistoricalPlayedTime.resolve(row.sourceLocal(), row.isoLocal());
            results.saveHistoricalResult(GuestSlots.balanceResult(result), time, row.tournament());
        }
        facts.advanceRevision();
        return seasonId;
    }
}
