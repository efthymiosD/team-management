package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.domain.port.ResultPlayedTimeDataValue;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

final class HistoricalPlayedTime {

    private static final ZoneId SOURCE_ZONE = ZoneId.of("Europe/Warsaw");
    private static final String POLICY = "WARSAW_LOCAL_REQUIRE_UNIQUE_OFFSET_V1";

    private HistoricalPlayedTime() {}

    static ResultPlayedTimeDataValue resolve(String sourceLocal, String isoLocal) {
        if (isoLocal != null) {
            try {
                var local = LocalDateTime.parse(isoLocal);
                var offsets = SOURCE_ZONE.getRules().getValidOffsets(local);
                if (offsets.size() == 1) {
                    return new ResultPlayedTimeDataValue(sourceLocal, SOURCE_ZONE.getId(), POLICY,
                            local.toInstant(offsets.getFirst()));
                }
            } catch (DateTimeParseException invalid) {
                return unresolved(sourceLocal);
            }
        }
        return unresolved(sourceLocal);
    }

    private static ResultPlayedTimeDataValue unresolved(String sourceLocal) {
        return new ResultPlayedTimeDataValue(sourceLocal, SOURCE_ZONE.getId(), POLICY, null);
    }
}
