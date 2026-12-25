package com.decoupledx.teammanagement.webui;

record MatchScheduleView(MatchTimeView start, MatchTimeView end, String startOffset,
        String endOffset) {
}
