package com.decoupledx.teammanagement.season.adapter.web;

import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonEndInfo;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SeasonController {

    private final SeasonApi seasons;

    SeasonController(SeasonApi seasons) {
        this.seasons = seasons;
    }

    /** Team admins only (the gate is inside the domain); 409 on double end. */
    @PostMapping("/api/teams/{teamId}/seasons/end")
    SeasonEndInfo end(@PathVariable UUID teamId) {
        return seasons.endSeason(teamId);
    }

    @GetMapping("/api/teams/{teamId}/seasons")
    List<SeasonInfo> seasons(@PathVariable UUID teamId) {
        return seasons.seasons(teamId);
    }
}
