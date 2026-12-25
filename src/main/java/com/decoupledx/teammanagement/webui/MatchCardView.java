package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

record MatchCardView(
        UUID id,
        String title,
        String statusClass,
        String statusText,
        String countText,
        String sideText,
        UUID teamId,
        String teamName,
        boolean isAdmin,
        String presetText,
        int meterPercent,
        boolean myBallot,
        boolean confirmed,
        boolean windowOpen,
        boolean kickedOff,
        MatchScheduleView schedule,
        Integer resultScoreA,
        Integer resultScoreB,
        String resultSideAText,
        String resultSideBText,
        String kickOffBoxDay,
        String kickOffBoxMonth,
        MatchTimeView votingCloses,
        String votingOffset,
        List<ParticipantChipView> participants,
        String rosterSummary) {
}
