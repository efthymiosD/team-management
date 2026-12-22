package com.decoupledx.teammanagement.team.adapter.api;

import java.util.UUID;

/**
 * One of the acting viewer's CURRENT teams with its attribution (name, logo)
 * and the viewer's admin state — the batched directory behind the matches
 * aggregate (plan-v5 delta D-P01 rev). profileId is the viewer's own player
 * profile (the same on every entry; carried so match-domain consumers can
 * resolve their ballots without another query).
 */
public record TeamDirectoryInfo(UUID profileId, UUID teamId, String name, String logoPath,
        boolean admin) {
}
