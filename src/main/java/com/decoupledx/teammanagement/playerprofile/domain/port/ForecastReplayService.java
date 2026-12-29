package com.decoupledx.teammanagement.playerprofile.domain.port;

import java.util.List;

/// Read-only, from-scratch comparison of ordinary historical match facts. Tournament/other formats
/// are excluded by the source adapter before calling; nothing here updates live ratings.
public interface ForecastReplayService {

    ForecastReplayReportDataValue compare(List<RatingReplayGameDataValue> ordinary);
}
