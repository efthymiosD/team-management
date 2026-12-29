package com.decoupledx.teammanagement.match.adapter.web;

import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MatchResultController {

    private final MatchApi matches;

    MatchResultController(MatchApi matches) {
        this.matches = matches;
    }

    @PostMapping("/api/teams/{teamId}/matches/{matchId}/result")
    @ResponseStatus(HttpStatus.CREATED)
    ResultInfo record(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody RecordResultRequest request) {
        return matches.recordResult(teamId, matchId, request.scoreA(), request.scoreB(),
                request.sideA(), request.sideB(), request.guestsA(), request.guestsB());
    }

    @GetMapping("/api/teams/{teamId}/matches/{matchId}/result")
    ResultInfo result(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        return matches.result(teamId, matchId);
    }

    @PutMapping("/api/teams/{teamId}/matches/{matchId}/result")
    ResultInfo edit(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody EditResultRequest request) {
        return matches.editResult(teamId, matchId, request.scoreA(), request.scoreB(),
                request.version());
    }

    @DeleteMapping("/api/teams/{teamId}/matches/{matchId}/result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        matches.deleteResult(teamId, matchId);
    }
}
