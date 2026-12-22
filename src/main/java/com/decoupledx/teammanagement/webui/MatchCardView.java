package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

/**
 * One match on the matches pages (Alternative C, plan-v5): the status pill
 * already branched (kicked-off → confirmed → past-close → open — never on
 * votingOpen alone), pre-translated texts, the team attribution (aggregate
 * rows; null on the team-scoped page where the model carries the team), the
 * meter percentage, the preset's display text, and the affordance inputs
 * (which size radio is marked, the admin confirm label — null when the
 * control is absent).
 */
record MatchCardView(
        UUID id,
        String title,
        String statusClass,
        String statusText,
        String countText,
        String sideText,
        UUID teamId,
        String teamName,
        String teamLogoPath,
        boolean isAdmin,
        String presetText,
        int meterPercent,
        boolean myBallot,
        boolean confirmed,
        boolean windowOpen,
        boolean pastClose,
        boolean kickedOff,
        boolean closesAtKickOff,
        MatchTimeView kickOff,
        String kickOffBoxDay,
        String kickOffBoxMonth,
        MatchTimeView votingCloses,
        List<ParticipantChipView> participants,
        String rosterSummary,
        Integer moreParticipants,
        int requiredTeamSize,
        int checkedSize,
        String confirmLabel) {
}
