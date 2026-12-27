package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface RatingReplayRepository {

    RatingPublicationDataValue lockPublication();

    void clearProjection();

    List<RatingReplayEntryDataValue> loadEntries(Collection<UUID> ids);

    void saveEntries(Collection<RatingReplayEntryDataValue> entries);

    void saveExclusions(Map<String, String> exclusions);

    void publish(RatingPublicationDataValue publication);
}
