package com.decoupledx.teammanagement.matchsides.adapter.web;

import com.decoupledx.teammanagement.matchsides.adapter.api.ProposalInfo;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalService;
import com.decoupledx.teammanagement.matchsides.domain.port.ProposalViewDataValue;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/teams/{teamId}/matches/{matchId}/proposal")
@RequiredArgsConstructor
class ProposalController {

    private final ProposalService proposals;

    @PostMapping
    ResponseEntity<ProposalInfo> propose(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        return response(HttpStatus.CREATED, proposals.propose(teamId, matchId));
    }

    @GetMapping
    ResponseEntity<ProposalInfo> proposal(@PathVariable UUID teamId, @PathVariable UUID matchId) {
        return response(HttpStatus.OK, proposals.proposal(teamId, matchId));
    }

    @PostMapping("/swaps")
    ResponseEntity<ProposalInfo> swap(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody SwapProposalRequest request) {
        return response(HttpStatus.OK, proposals.swap(teamId, matchId, request.revision(), request.playerA(), request.playerB()));
    }

    @PostMapping("/regenerate")
    ResponseEntity<ProposalInfo> regenerate(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody ProposalRevisionRequest request) {
        return response(HttpStatus.OK, proposals.regenerate(teamId, matchId, request.revision()));
    }

    @PostMapping("/finalize")
    ResponseEntity<ProposalInfo> finalizeProposal(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @Valid @RequestBody ProposalRevisionRequest request) {
        return response(HttpStatus.OK, proposals.finalizeProposal(teamId, matchId, request.revision()));
    }

    private static ResponseEntity<ProposalInfo> response(HttpStatus status, ProposalViewDataValue view) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(ProposalInfo.from(view));
    }
}
