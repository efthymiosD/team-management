package com.decoupledx.teammanagement.playerprofile.adapter.persistence;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingIdentityRepository;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
class RatingIdentityPersistenceAdapter implements RatingIdentityRepository {

    private final JdbcTemplate jdbc;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long lockRevision() {
        return jdbc.queryForObject("""
                SELECT revision FROM player_rating_identity_revision WHERE singleton FOR UPDATE
                """, Long.class);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void addAlias(UUID pendingId, UUID canonicalId) {
        jdbc.update("INSERT INTO player_rating_aliases (former_id, canonical_id) VALUES (?, ?)",
                pendingId, canonicalId);
        jdbc.update("UPDATE player_rating_identity_revision SET revision = revision + 1 WHERE singleton");
    }

    @Override
    public Map<UUID, UUID> aliases(Collection<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.query("""
                SELECT former_id, canonical_id
                FROM player_rating_aliases WHERE former_id = ANY (?)
                """, ps -> ps.setObject(1, profileIds.toArray(UUID[]::new)), rs -> {
            Map<UUID, UUID> aliases = new HashMap<>();
            while (rs.next()) {
                aliases.put(rs.getObject("former_id", UUID.class), rs.getObject("canonical_id", UUID.class));
            }
            return aliases;
        });
    }
}
