package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

/// The proposal panel inside one matches-page disclosure (the approved
/// §1.1–1.3/§1.7/§1.8 presentation): side zones with locked name chips and
/// the server-computed per-side totals, the quiet/admin caption, the
/// collapsible balance strip and the eligibility-gated controls. Every
/// number arrives pre-rendered from the proposal payload (the page never
/// sums); absent payload fields (power-blind views, empty bench) simply
/// leave the structure without the number.
record ProposalPanelView(
        UUID teamId,
        UUID matchId,
        boolean proposalsEnabled,
        boolean eligible,
        boolean hasProposal,
        boolean legacy,
        boolean windowClosed,
        String badgeText,
        String caption,
        String seedLine,
        long revision,
        Integer totalPowerA,
        Integer totalPowerB,
        Integer totalPowerBench,
        List<ProposalChipView> sideA,
        List<ProposalChipView> sideB,
        List<ProposalChipView> bench,
        List<ProposalChipView> swapOptions,
        List<BalanceRowView> balanceRows,
        String missingNote) {

    ProposalPanelView {
        sideA = List.copyOf(sideA);
        sideB = List.copyOf(sideB);
        bench = List.copyOf(bench);
        swapOptions = List.copyOf(swapOptions);
        balanceRows = List.copyOf(balanceRows);
    }
}
