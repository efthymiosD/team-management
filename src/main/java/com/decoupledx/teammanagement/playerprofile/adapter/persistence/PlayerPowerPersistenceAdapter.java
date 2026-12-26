package com.decoupledx.teammanagement.playerprofile.adapter.persistence;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerPowerRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PowerProfileDataValue;
import java.sql.Array;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PlayerPowerPersistenceAdapter implements PlayerPowerRepository {

    private final NamedParameterJdbcTemplate named;

    @Override
    public List<PowerProfileDataValue> findAll(Collection<UUID> profileIds) {
        return named.query("""
                SELECT p.id, power.power,
                       array_agg(pos.position ORDER BY pos.sort_order)
                           FILTER (WHERE pos.position IS NOT NULL) AS positions
                FROM player_profiles p
                LEFT JOIN player_power power ON power.profile_id = p.id
                LEFT JOIN player_preferred_positions pos ON pos.profile_id = p.id
                WHERE p.id IN (:profileIds)
                GROUP BY p.id, power.power
                """, Map.of("profileIds", profileIds), (rs, _) -> {
                    Array positions = rs.getArray("positions");
                    try {
                        List<PreferredPosition> roles = positions == null ? List.of()
                                : Arrays.stream((String[]) positions.getArray()).map(PreferredPosition::valueOf).toList();
                        return new PowerProfileDataValue(rs.getObject("id", UUID.class),
                                rs.getObject("power", Integer.class), roles);
                    } finally {
                        if (positions != null) {
                            positions.free();
                        }
                    }
                });
    }
}
