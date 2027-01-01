package com.decoupledx.teammanagement.webui;

/// The kicked-off row's result area for admins: the blocked-before-scheduled-
/// end note, Phase L / Phase S per the confirmed draft, or the recorded view.
/// Exactly one of the three renders; {@code null} board/score fields mean the
/// phase is absent (Phase S only renders from a confirmed draft).
record ResultEntryView(
        boolean ended,
        String notEndedText,
        ResultBoardView board,
        ResultScoreView score,
        ResultRecordedView recorded) {
}
