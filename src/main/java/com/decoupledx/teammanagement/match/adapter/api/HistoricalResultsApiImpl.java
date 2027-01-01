package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.teammanagement.match.domain.ResultSide;
import com.decoupledx.teammanagement.match.domain.port.HistoricalReplacementDataValue;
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
    public UUID insert(UUID teamId, UUID actorId, String batchId, List<HistoricalResultInfo> results) {
        return imports.insert(teamId, actorId, batchId, results.stream()
                .map(HistoricalResultsApiImpl::result).toList());
    }

    @Override
    public void replaceImported(UUID actorId, List<HistoricalReplacementInfo> replacements) {
        imports.replaceImported(actorId, replacements.stream()
                .map(replacement -> new HistoricalReplacementDataValue(replacement.resultId(),
                        result(replacement.row())))
                .toList());
    }

    private static HistoricalResultDataValue result(HistoricalResultInfo row) {
        var sides = Stream.concat(side(row.sideA(), ResultSide.A), side(row.sideB(), ResultSide.B)).toList();
        return new HistoricalResultDataValue(row.sourceRow(), row.label(), row.kickOff(),
                row.scoreA(), row.scoreB(), row.guestsA(), row.guestsB(), row.fingerprint(), sides);
    }

    private static Stream<RecordedSideDataValue> side(List<ResultParticipantInfo> players, ResultSide side) {
        return players.stream().map(player -> new RecordedSideDataValue(player.profileId(), side, player.fullName()));
    }
}
