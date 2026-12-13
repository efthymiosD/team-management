package com.decoupledx.teammanagement.webui;

/**
 * One frozen post-kick-off participant chip: the denormalized name plus the
 * pre-translated "voted {date}" caption.
 */
record ParticipantChipView(String fullName, String votedOn) {
}
