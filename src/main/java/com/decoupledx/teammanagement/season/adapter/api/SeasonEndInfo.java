package com.decoupledx.teammanagement.season.adapter.api;

import java.util.UUID;

/**
 * The season end's result: the archived season (closed) and the NEW open
 * season it auto-opened, in one transaction. The archived ranking rows
 * materialize asynchronously (ranking's SeasonEnded reaction).
 */
public record SeasonEndInfo(
        UUID archivedSeasonId,
        int archivedSequence,
        UUID newSeasonId,
        int newSequence) {
}
