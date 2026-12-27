package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;
import java.util.Map;

public interface RatingReplayService {

    long lockIdentityRevision();

    String modelVersion();

    RatingPublicationDataValue lockPublication();

    void clearProjection();

    Map<String, Long> replayPage(long revision, List<RatingReplayGameDataValue> games);

    void publish(RatingPublicationDataValue publication);
}
