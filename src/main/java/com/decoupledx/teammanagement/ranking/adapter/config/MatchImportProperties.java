package com.decoupledx.teammanagement.ranking.adapter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/// The batch MATCH import's input bounds (FEAT-003): the game count cap and
/// the request byte cap (friendly 400s before any write). The player import's
/// `max-players` binds through the team module's own properties record.
@ConfigurationProperties("app.import")
public record MatchImportProperties(
        @DefaultValue({"200"}) int maxGames,
        @DefaultValue({"262144"}) long maxBytes) {
}
