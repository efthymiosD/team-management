package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.UUID;

/// One upcoming/past match card as the page renders it. The upcoming panel
/// carries the ballot voters bar (meter + vote-time roster + queue strip +
/// per-state copy); the past rows keep the frozen link roster. All state
/// copy is prebuilt translated text (no browser math, no hardcoded English).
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
        MeterView meter,
        boolean myBallot,
        boolean confirmed,
        boolean windowOpen,
        boolean kickedOff,
        boolean cancelled,
        boolean played,
        boolean ballotClosed,
        MatchScheduleView schedule,
        Integer resultScoreA,
        Integer resultScoreB,
        String resultSideAText,
        String resultSideBText,
        String kickOffBoxDay,
        String kickOffBoxMonth,
        MatchTimeView votingCloses,
        String votingOffset,
        String countdownText,
        String bannerText,
        String hint,
        String meterRowText,
        String meterSideText,
        List<VoterView> voters,
        String votersCaption,
        String queueStripText,
        List<ParticipantChipView> participants,
        String rosterSummary,
        FillInView fillIn,
        ProposalPanelView proposal,
        ResultEntryView resultEntry) {
}
