package com.decoupledx.teammanagement.playerprofile.adapter.api;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingPublicationDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayService;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingSourceDataValue;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
class RatingReplayApiImpl implements RatingReplayApi {

    private final RatingReplayService replay;

    @Override
    public long lockIdentityRevision() {
        return replay.lockIdentityRevision();
    }

    @Override
    public String modelVersion() {
        return replay.modelVersion();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public RatingPublicationInfo lockPublication() {
        var publication = replay.lockPublication();
        var source = publication.source();
        return new RatingPublicationInfo(publication.revision(), source == null ? null
                : new RatingSourceInfo(source.resultRevision(), source.identityRevision(), source.modelVersion(),
                        source.eligibilityVersion()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearProjection() {
        replay.clearProjection();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Long> replayPage(long revision, List<RatingReplayGameInfo> games) {
        return replay.replayPage(revision, games.stream()
                .map(game -> new RatingReplayGameDataValue(game.sourceKey(), game.playedAt(), game.eligible(),
                        game.scoreA(), game.scoreB(), game.sideA(), game.sideB(), game.guestsA(), game.guestsB()))
                .toList());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(RatingPublicationInfo publication) {
        var source = publication.source();
        replay.publish(new RatingPublicationDataValue(publication.revision(),
                new RatingSourceDataValue(source.resultRevision(), source.identityRevision(),
                        source.modelVersion(), source.eligibilityVersion())));
    }
}
