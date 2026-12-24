package com.decoupledx.teammanagement.season.adapter.api;

import java.util.UUID;

/**
 * A team's season as the API sees it (the write-path edge payload): the
 * open season resolved for a team — created lazily as Season 1 when
 * missing.
 */
public record SeasonInfo(UUID seasonId, UUID teamId, int sequence) {
}
