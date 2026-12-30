package com.decoupledx.teammanagement.webui;

import java.util.List;

/// The admin fill-in disclosure for a CLOSED still-DRAFT match: non-voting
/// teammates + guests until the roster reaches exactly one active preset —
/// ONE all-or-nothing POST (the server rejects any other total honestly).
record FillInView(List<FillInOptionView> members) {

    FillInView {
        members = List.copyOf(members);
    }
}
