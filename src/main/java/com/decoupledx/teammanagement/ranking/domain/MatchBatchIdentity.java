package com.decoupledx.teammanagement.ranking.domain;

import com.decoupledx.teammanagement.ranking.domain.port.MatchBatchGameDataValue;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/// Pure batch reference values (FEAT-003, plan v2): identity is the TEAM +
/// NORMALIZED KICK-OFF INSTANT (decision D12) — the canonical batch hash and
/// the per-game fingerprint are REFERENCE values only (audit + persisted
/// provenance), never duplicate guards. Raw text feeds the digest so the
/// mapping stays deterministic across JVMs.
final class MatchBatchIdentity {

    private MatchBatchIdentity() {}

    /// The canonical SHA-256 content hash of the batch (hex) — the audit
    /// record's reference value.
    static String canonicalHash(UUID teamId, List<MatchBatchGameDataValue> games) {
        List<String> lines = new ArrayList<>(games.size());
        for (var game : games) {
            lines.add(normalized(teamId, game));
        }
        lines.sort(String::compareTo);
        return sha256(String.join("\n", lines));
    }

    /// The normalized fingerprint text of one game — the value persisted on
    /// match_results.import_fingerprint (provenance reference).
    static String fingerprint(UUID teamId, OffsetDateTime kickOff, int scoreA, int scoreB,
            List<String> sideA, List<String> sideB) {
        return normalized(teamId, kickOff, scoreA, scoreB, sideA, sideB);
    }

    private static String normalized(UUID teamId, MatchBatchGameDataValue game) {
        return normalized(teamId, kickOffOf(game), game.scoreA(), game.scoreB(),
                game.sideA(), game.sideB());
    }

    private static String normalized(UUID teamId, OffsetDateTime kickOff, int scoreA, int scoreB,
            List<String> sideA, List<String> sideB) {
        return teamId + "|" + kickOff.toInstant() + "|" + scoreA + "|" + scoreB + "|"
                + sorted(sideA) + "|" + sorted(sideB);
    }

    private static String sorted(List<String> names) {
        Set<String> sorted = new LinkedHashSet<>(names);
        return List.copyOf(sorted).stream().sorted().reduce((a, b) -> a + "," + b).orElse("");
    }

    private static OffsetDateTime kickOffOf(MatchBatchGameDataValue game) {
        return OffsetDateTime.parse(game.kickOff());
    }

    private static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missingJdkAlgorithm) {
            throw new IllegalStateException("SHA-256 is unavailable", missingJdkAlgorithm);
        }
    }
}
