package com.decoupledx.teammanagement.team.adapter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/// The batch PLAYER import's input bounds (FEAT-003): the roster size cap and
/// the request byte cap (friendly 400s before any write). The match import's
/// `max-games` binds through the ranking module's own properties record.
@ConfigurationProperties("app.import")
public record MemberImportProperties(
        @DefaultValue({"100"}) int maxPlayers,
        @DefaultValue({"262144"}) long maxBytes) {
}
