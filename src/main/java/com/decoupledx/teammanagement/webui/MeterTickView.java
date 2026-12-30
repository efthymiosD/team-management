package com.decoupledx.teammanagement.webui;

/// One active preset threshold on the voters bar: its position on the scale
/// (% of the largest active preset), whether the count has met it, and
/// whether it is the scale's end (rendered flush right).
record MeterTickView(int players, int percent, boolean met, boolean last) {
}
