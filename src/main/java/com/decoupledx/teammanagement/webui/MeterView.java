package com.decoupledx.teammanagement.webui;

import java.util.List;

/// The voters bar: fill percent against the LARGEST active preset, a tick
/// for EVERY active threshold, and the screen-reader summary + thresholds
/// line (not color-alone, not hover-only).
record MeterView(int percent, List<MeterTickView> ticks, String srLabel,
        String srThresholds) {

    MeterView {
        ticks = List.copyOf(ticks);
    }
}
