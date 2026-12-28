package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.domain.ResultSide;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultService;
import com.decoupledx.teammanagement.match.domain.port.RecordedSideDataValue;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class HistoricalResultsApiImpl implements HistoricalResultsApi {

    private final HistoricalResultService imports;

    @Override
    public UUID insert(UUID teamId, UUID actorId, String datasetId, List<HistoricalResultInfo> results) {
        return imports.insert(teamId, actorId, datasetId, results.stream()
                .map(HistoricalResultsApiImpl::result).toList());
    }

    private static HistoricalResultDataValue result(HistoricalResultInfo row) {
        var sides = Stream.concat(side(row.sideA(), ResultSide.A), side(row.sideB(), ResultSide.B)).toList();
        return new HistoricalResultDataValue(row.sourceRow(), row.sourceLocal(), row.isoLocal(), row.tournament(),
                row.scoreA(), row.scoreB(), row.guestsA(), row.guestsB(), sides);
    }

    private static Stream<RecordedSideDataValue> side(List<ResultParticipantInfo> players, ResultSide side) {
        return players.stream().map(player -> new RecordedSideDataValue(player.profileId(), side, player.fullName()));
    }
}
