package com.decoupledx.teammanagement.playerprofile.adapter.persistence;
import com.decoupledx.common.transaction.TransactionRunner;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class PlayerProfilePersistenceAdapter implements PlayerProfileRepository {

    private final PlayerProfileJpaRepository profiles;
    private final TransactionRunner tx;
    private final JdbcTemplate jdbc;

    @Override
    public PlayerProfileDataValue save(PlayerProfileDataValue profile) {
        if (profile.id() != null) {
            // UPDATE branch (row expected): constraint races at flush time
            // surface honestly to the caller (the claim flow translates them
            // per loss mode in ProfileClaimServiceImpl). On a miss the
            // fall-through INSERT handles the assigned-id provisioning flow,
            // with its own insert-race recovery.
            PlayerProfileEntity existing = profiles.findById(profile.id()).orElse(null);
            if (existing != null) {
                existing.syncFrom(profile);
                PlayerProfileDataValue saved = profiles.saveAndFlush(existing).toData();
                replacePositions(saved.id(), profile);
                return withPositions(saved, profile.preferredPositions());
            }
        }
        try {
            PlayerProfileDataValue saved = profiles.saveAndFlush(
                    new PlayerProfileEntity(profile)).toData();
            replacePositions(saved.id(), profile);
            return withPositions(saved, profile.preferredPositions());
        } catch (DataIntegrityViolationException conflict) {
            // Parallel first-use provisioning (account-claiming race); the
            // loser recovers the winner's row in its own unit (ADR-0002).
            // Claim-token races surface on the UPDATE branch — never here.
            return recoverExistingOrRethrow(profile, conflict);
        } catch (ConcurrencyFailureException deadlock) {
            return recoverExistingOrRethrow(profile, deadlock);
        }
    }

    private PlayerProfileDataValue recoverExistingOrRethrow(PlayerProfileDataValue profile,
            RuntimeException conflict) {
        if (profile.accountId() != null) {
            PlayerProfileDataValue winner = findByAccount(profile.accountId());
            if (winner != null) {
                return winner;
            }
        }
        throw conflict;
    }

    @Override
    public PlayerProfileDataValue find(UUID profileId) {
        return withPositions(profiles.findById(profileId).map(PlayerProfileEntity::toData)
                .orElse(null), positionsByIds(List.of(profileId)).get(profileId));
    }

    @Override
    public PlayerProfileDataValue findByAccount(UUID accountId) {
        PlayerProfileEntity entity = profiles.findByAccountId(accountId);
        if (entity == null) {
            return null;
        }
        return withPositions(entity.toData(),
                positionsByIds(List.of(entity.getId())).get(entity.getId()));
    }

    @Override
    public PlayerProfileDataValue findByClaimTokenHash(String claimTokenHash) {
        PlayerProfileEntity entity = profiles.findByClaimTokenHash(claimTokenHash);
        if (entity == null) {
            return null;
        }
        return withPositions(entity.toData(),
                positionsByIds(List.of(entity.getId())).get(entity.getId()));
    }

    @Override
    public boolean consumeClaimToken(UUID profileId, String tokenHash) {
        return tx.run(() -> {
            try {
                return profiles.consumeClaimToken(profileId, tokenHash) == 1;
            } catch (ConcurrencyFailureException lostUpdateRace) {
                // 40P01-class race on the guarded UPDATE: the honest
                // already-claimed translation, resolved INSIDE the work.
                return false;
            }
        });
    }

    @Override
    public void deleteById(UUID profileId) {
        jdbc.update("DELETE FROM player_preferred_positions WHERE profile_id = ?", profileId);
        profiles.deleteById(profileId);
    }

    @Override
    public List<PlayerProfileDataValue> findAllByIds(Collection<UUID> profileIds) {
        if (profileIds.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<PreferredPosition>> positionsById = positionsByIds(profileIds);
        return profiles.findAllByIdIn(profileIds).stream()
                .map(entity -> withPositions(entity.toData(),
                        positionsById.get(entity.getId())))
                .toList();
    }

    /**
     * The ordered multi-selection lives in the child table; every save
     * rewrites the profile's rows (replace semantics) and every read
     * resolves them ordered by sort_order (primary first).
     */
    private Map<UUID, List<PreferredPosition>> positionsByIds(Collection<UUID> profileIds) {
        Map<UUID, List<PreferredPosition>> positions = new LinkedHashMap<>();
        jdbc.query("SELECT profile_id, position FROM player_preferred_positions "
                        + "WHERE profile_id IN ("
                        + String.join(",", java.util.Collections.nCopies(profileIds.size(), "?"))
                        + ") ORDER BY profile_id, sort_order",
                rs -> {
                    positions.computeIfAbsent(UUID.fromString(rs.getString("profile_id")),
                                    key -> new ArrayList<>())
                            .add(PreferredPosition.valueOf(rs.getString("position")));
                }, profileIds.toArray());
        return positions;
    }

    private void replacePositions(UUID profileId, PlayerProfileDataValue profile) {
        jdbc.update("DELETE FROM player_preferred_positions WHERE profile_id = ?", profileId);
        jdbc.batchUpdate("INSERT INTO player_preferred_positions "
                        + "(profile_id, position, sort_order) VALUES (?, ?, ?)",
                profile.preferredPositions(), profile.preferredPositions().size(),
                (ps, role) -> {
                    ps.setObject(1, profileId);
                    ps.setString(2, role.name());
                    ps.setInt(3, profile.preferredPositions().indexOf(role) + 1);
                });
    }

    private PlayerProfileDataValue withPositions(PlayerProfileDataValue profile,
            List<PreferredPosition> positions) {
        if (profile == null) {
            return null;
        }
        return new PlayerProfileDataValue(profile.id(), profile.fullName(), profile.phone(),
                profile.birthDate(), profile.nationality(),
                positions == null ? List.of() : positions, profile.photoPath(),
                profile.accountId(), profile.claimTokenHash(),
                profile.createdAt(), profile.updatedAt(), profile.version());
    }
}
