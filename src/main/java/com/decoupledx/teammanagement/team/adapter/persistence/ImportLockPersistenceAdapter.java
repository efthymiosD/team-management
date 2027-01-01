package com.decoupledx.teammanagement.team.adapter.persistence;

import com.decoupledx.teammanagement.team.domain.port.ImportLockPort;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class ImportLockPersistenceAdapter implements ImportLockPort {

    /// Transaction-scoped TRY-lock (never blocks): a concurrent import for
    /// the same team is the honest 409, not a queue. The key is the team
    /// UUID's least-significant 64 bits — collision-free in practice and
    /// stable across JVMs.
    private static final String TRY_LOCK =
            "SELECT pg_try_advisory_xact_lock(?)";

    private final JdbcTemplate jdbc;

    @Override
    public boolean tryLock(UUID teamId) {
        Boolean acquired = jdbc.queryForObject(TRY_LOCK, Boolean.class, key(teamId));
        return Boolean.TRUE.equals(acquired);
    }

    private static long key(UUID teamId) {
        return teamId.getLeastSignificantBits();
    }
}
