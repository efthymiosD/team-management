package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi;
import com.decoupledx.teammanagement.match.adapter.api.RatingFactInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingPublicationInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingReplayApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingReplayGameInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingSourceInfo;
import com.decoupledx.teammanagement.ranking.domain.port.GlobalRatingService;
import com.decoupledx.teammanagement.ranking.domain.port.RatingBatchDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RequiredArgsConstructor
class GlobalRatingServiceImpl implements GlobalRatingService {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalRatingServiceImpl.class);
    private static final int PAGE_SIZE = 64;
    private static final String ELIGIBILITY_VERSION = "explicit-eligibility-minimum-guest-padding-v3";

    private final MatchRatingFactsApi facts;
    private final RatingReplayApi replay;
    private final PlayerProfileApi profiles;
    private final TransactionRunner tx;

    @Override
    public RatingPublicationInfo refresh() {
        try {
            return tx.run(this::refreshUnderGuards);
        } catch (RuntimeException failure) {
            LOG.warn("Rating replay failed: {}", failure.getClass().getSimpleName());
            throw failure;
        }
    }

    @Override
    public void recoverOnStartup() {
        try {
            refresh();
        } catch (RuntimeException failure) {
            LOG.warn("Rating startup recovery did not publish; freshness checks will reject stale ratings");
        }
    }

    @Override
    public RatingBatchDataValue currentRatings(Collection<UUID> profileIds) {
        return freshRatings(profileIds).orElseThrow(() -> new BusinessException(ErrorCode.RATINGS_NOT_CURRENT));
    }

    @Override
    public Optional<RatingBatchDataValue> freshRatings(Collection<UUID> profileIds) {
        return tx.run(() -> {
            RatingSourceInfo source = lockSources();
            RatingPublicationInfo publication = replay.lockPublication();
            if (!source.equals(publication.source())) {
                LOG.warn("Rejected stale rating read at result revision {} and identity revision {}",
                        source.resultRevision(), source.identityRevision());
                return Optional.empty();
            }
            return Optional.of(new RatingBatchDataValue(publication, profiles.ratingProfiles(profileIds)));
        });
    }

    private RatingPublicationInfo refreshUnderGuards() {
        long start = System.nanoTime();
        RatingSourceInfo source = lockSources();
        RatingPublicationInfo current = replay.lockPublication();
        if (source.equals(current.source())) {
            return current;
        }
        long revision = Math.incrementExact(current.revision());
        replay.clearProjection();
        Map<String, Long> exclusions = replayChronology(revision);
        long unresolved = facts.unresolvedPlayedTimes();
        if (!source.equals(lockSources())) {
            throw new BusinessException(ErrorCode.RATINGS_NOT_CURRENT);
        }
        var publication = new RatingPublicationInfo(revision, source);
        replay.publish(publication);
        LOG.info("Staged rating revision {} for result revision {} and identity revision {} in {} ms; "
                        + "previous publication: {}; excluded by reason: {}; unresolved played times: {}",
                revision, source.resultRevision(), source.identityRevision(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), current.revision(), exclusions, unresolved);
        return publication;
    }

    private Map<String, Long> replayChronology(long revision) {
        Map<String, Long> exclusions = new HashMap<>();
        Instant playedAt = null;
        String sourceKey = null;
        while (true) {
            var page = facts.pageAfter(playedAt, sourceKey, PAGE_SIZE);
            if (page.isEmpty()) {
                return exclusions;
            }
            replay.replayPage(revision, page.stream().map(GlobalRatingServiceImpl::game).toList())
                    .forEach((reason, count) -> exclusions.merge(reason, count, Long::sum));
            RatingFactInfo end = page.getLast();
            playedAt = end.playedAt();
            sourceKey = end.sourceKey();
        }
    }

    private RatingSourceInfo lockSources() {
        // Result writes take the Match guard before kickoff/season locks. Claims take only the identity
        // guard before consuming the token and changing memberships. Standings never hold these guards.
        return new RatingSourceInfo(facts.lockRevision(), replay.lockIdentityRevision(),
                replay.modelVersion(), ELIGIBILITY_VERSION);
    }

    private static RatingReplayGameInfo game(RatingFactInfo fact) {
        return new RatingReplayGameInfo(fact.sourceKey(), fact.playedAt(), fact.eligible(),
                fact.scoreA(), fact.scoreB(), fact.sideA(), fact.sideB(), fact.guestsA(), fact.guestsB());
    }
}
