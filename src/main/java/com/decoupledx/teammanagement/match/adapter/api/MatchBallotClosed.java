package com.decoupledx.teammanagement.match.adapter.api;

import com.decoupledx.common.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/// The ballot closed: the roster is captured (a re-close — a fill-in
/// confirmation or a roster replacement — replaces the record with a NEW
/// closedAt). The event's occurredAt carries that closedAt: a redelivery of
/// the SAME close is a no-op for the proposal writers; a LATER close
/// regenerates the current proposal.
public record MatchBallotClosed(UUID teamId, UUID matchId, Instant occurredAt) implements DomainEvent {
}
