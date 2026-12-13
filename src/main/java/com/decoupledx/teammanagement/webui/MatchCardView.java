package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

/**
 * The per-match card model (mockups §3–§6): the status pill already branched
 * (kicked-off → confirmed → past-close → open — never on votingOpen alone),
 * pre-translated texts, and the affordance inputs (which size radio is
 * marked, the admin confirm label — null when the control is absent).
 */
record MatchCardView(
        UUID id,
        String title,
        String statusClass,
        String statusText,
        String countText,
        String sideText,
        boolean myBallot,
        boolean confirmed,
        boolean windowOpen,
        boolean pastClose,
        boolean kickedOff,
        boolean closesAtKickOff,
        MatchTimeView kickOff,
        MatchTimeView votingCloses,
        List<ParticipantChipView> participants,
        Integer moreParticipants,
        int requiredTeamSize,
        int checkedSize,
        String confirmLabel) {
}
