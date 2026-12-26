package com.decoupledx.teammanagement.ranking.adapter.web;

import com.decoupledx.teammanagement.ranking.adapter.api.LeaderboardInfo;
import com.decoupledx.teammanagement.ranking.domain.port.LeaderboardService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class LeaderboardController {

    private final LeaderboardService rankings;

    @GetMapping("/api/teams/{teamId}/leaderboard")
    LeaderboardInfo leaderboard(@PathVariable UUID teamId, @RequestParam(required = false) UUID seasonId) {
        return rankings.leaderboard(teamId, seasonId);
    }
}
