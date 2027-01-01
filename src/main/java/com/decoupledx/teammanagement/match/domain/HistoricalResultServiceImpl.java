package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.domain.port.HistoricalReplacementDataValue;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.HistoricalResultService;
import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchResultRepository;
import com.decoupledx.teammanagement.match.domain.port.RatingFactsRepository;
import com.decoupledx.teammanagement.match.domain.port.ResultPlayedTimeDataValue;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/// Trusted batch writes for completed-match imports (FEAT-003): dataset
/// rows stamped to the team's OPEN season AT IMPORT TIME — ANY season
/// sequence (the Season-1 restriction is gone with the operator-file flow;
/// the season edge lazily creates Season 1 when the team has none). The
/// payload's offset kick-off ALWAYS resolves (CLIENT_OFFSET_V1), so every
/// imported row is history-sortable and rating-eligible.
@RequiredArgsConstructor
class HistoricalResultServiceImpl implements HistoricalResultService {

    static final String PLAYED_TIME_POLICY = "CLIENT_OFFSET_V1";

    private final SeasonApi seasons;
    private final MatchResultRepository results;
    private final RatingFactsRepository facts;
    private final Clock clock;

    @Override
    public UUID insert(UUID teamId, UUID actorId, String batchId, List<HistoricalResultDataValue> rows) {
        facts.lockRevision();
        UUID seasonId = seasons.lockOpenSeasonForTeam(teamId).seasonId();
        Instant now = clock.instant();
        for (var row : rows) {
            var result = MatchResult.imported(teamId, seasonId, batchId, row.sourceRow(), row.label(),
                    row.fingerprint(), row.scoreA(), row.scoreB(), row.sides(), actorId, now)
                    .toData().withGuests(row.guestsA(), row.guestsB());
            results.saveImportedResult(GuestSlots.balanceResult(result), playedTime(row));
        }
        facts.advanceRevision();
        return seasonId;
    }

    @Override
    public void replaceImported(UUID actorId, List<HistoricalReplacementDataValue> replacements) {
        if (replacements.isEmpty()) {
            return;
        }
        facts.lockRevision();
        Instant now = clock.instant();
        for (var replacement : replacements) {
            MatchResultDataValue existing = results.find(replacement.resultId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "replaced result vanished: " + replacement.resultId()));
            var row = replacement.row();
            var content = MatchResult.imported(existing.teamId(), existing.seasonId(),
                    existing.datasetId(), existing.sourceRow(), row.label(), row.fingerprint(),
                    row.scoreA(), row.scoreB(), row.sides(), actorId, now)
                    .toData().withGuests(row.guestsA(), row.guestsB());
            // Row identity + season stamp are preserved by the adapter; the
            // content (score, re-resolved sides, guests, label, played time)
            // is overwritten — the guests re-balance like a fresh import.
            results.replaceImported(existing.id(), GuestSlots.balanceResult(content),
                    playedTime(row));
        }
        facts.advanceRevision();
    }

    private static ResultPlayedTimeDataValue playedTime(HistoricalResultDataValue row) {
        OffsetDateTime kickOff = row.kickOff();
        return new ResultPlayedTimeDataValue(kickOff.toString(), kickOff.getOffset().getId(),
                PLAYED_TIME_POLICY, kickOff.toInstant());
    }
}
