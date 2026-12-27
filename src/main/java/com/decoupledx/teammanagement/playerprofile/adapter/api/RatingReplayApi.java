package com.decoupledx.teammanagement.playerprofile.adapter.api;

import java.util.List;
import java.util.Map;

/// Replay protocol for Ranking. Hold both source guards and the publication guard throughout replacement.
public interface RatingReplayApi {

    long lockIdentityRevision();

    String modelVersion();

    RatingPublicationInfo lockPublication();

    void clearProjection();

    Map<String, Long> replayPage(long revision, List<RatingReplayGameInfo> games);

    void publish(RatingPublicationInfo publication);
}
