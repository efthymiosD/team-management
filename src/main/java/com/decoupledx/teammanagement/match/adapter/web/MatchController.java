package com.decoupledx.teammanagement.match.adapter.web;

import com.decoupledx.teammanagement.match.adapter.api.MatchHistoryInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.domain.port.MatchAdministrationService;
import com.decoupledx.teammanagement.match.domain.port.MatchBallotService;
import com.decoupledx.teammanagement.match.domain.port.MatchCreationService;
import com.decoupledx.teammanagement.match.domain.port.MatchHistoryService;
import com.decoupledx.teammanagement.match.domain.port.MatchQueryService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Pure delegation: request DTO → inbound port call (ADR-0002 — controllers
 * never resolve the acting account, the domain does).
 */
@RestController
@RequiredArgsConstructor
class MatchController {

    private final MatchCreationService matchCreation;
    private final MatchQueryService matchQuery;
    private final MatchBallotService matchBallots;
    private final MatchAdministrationService matchAdministration;
    private final MatchHistoryService matchHistory;

    @PostMapping("/api/teams/{teamId}/matches")
    @ResponseStatus(HttpStatus.CREATED)
    MatchInfo create(@PathVariable UUID teamId, @Valid @RequestBody MatchCreateRequest request) {
        return matchCreation.create(teamId, request.startsAt(), request.closesPreset(),
                request.label(), request.durationMinutes());
    }

    @GetMapping("/api/teams/{teamId}/matches")
    List<MatchInfo> list(@PathVariable UUID teamId) {
        return matchQuery.list(teamId);
    }

    @GetMapping("/api/teams/{teamId}/matches/{matchId}")
    MatchInfo detail(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        return matchQuery.detail(teamId, matchId);
    }

    /** The member-facing match history (REQ-24) — newest kick-off first. */
    @GetMapping("/api/teams/{teamId}/matches/history")
    List<MatchHistoryInfo> history(@PathVariable UUID teamId) {
        return matchHistory.history(teamId);
    }

    /** The remaining slots for a date — a bare JSON array of HH:mm strings. */
    @GetMapping("/api/teams/{teamId}/kick-off-slots")
    List<String> kickOffSlots(@PathVariable UUID teamId,
            @RequestParam(required = false) String date) {
        return matchQuery.remainingSlots(teamId, date);
    }

    @PostMapping("/api/teams/{teamId}/matches/{matchId}/ballot")
    @ResponseStatus(HttpStatus.CREATED)
    MatchInfo optIn(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        return matchBallots.optIn(teamId, matchId);
    }

    @DeleteMapping("/api/teams/{teamId}/matches/{matchId}/ballot")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void optOut(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        matchBallots.optOut(teamId, matchId);
    }

    /** House convention: POST action endpoints (no PATCH). */
    @PostMapping("/api/teams/{teamId}/matches/{matchId}/confirm")
    MatchInfo confirm(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody(required = false) MatchConfirmRequest request) {
        return matchAdministration.confirm(teamId, matchId,
                request == null ? null : request.additionalMembers(),
                request == null ? null : request.guests());
    }

    @PostMapping("/api/teams/{teamId}/matches/{matchId}/cancel")
    MatchInfo cancel(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        return matchAdministration.cancel(teamId, matchId);
    }

    @PostMapping("/api/teams/{teamId}/matches/{matchId}/replace")
    MatchInfo replaceRosterMember(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody MatchReplaceRosterRequest request) {
        return matchAdministration.replaceRosterMember(teamId, matchId, request.outProfileId(),
                request.inProfileId());
    }
}
