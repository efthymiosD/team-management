package com.decoupledx.teammanagement.match.adapter.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/// The ballot's format presets: the ACTIVE confirm presets (default 10/12)
/// and the RESERVED ones (default 15/18 — subs/tournament, a coming-soon
/// affordance only). Validated at startup (ascending, unique, ≥ 2).
@ConfigurationProperties("app.match.ballot")
public record MatchBallotProperties(
        @DefaultValue({"10", "12"}) List<Integer> presets,
        @DefaultValue({"15", "18"}) List<Integer> reservedPresets) {
}
