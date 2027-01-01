package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.teammanagement.matchsides.adapter.api.ProposalInfo;
import com.decoupledx.teammanagement.matchsides.adapter.api.ProposalPlayerInfo;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/// Builds the panel view from the proposal payload — the payload already
/// carries every number gated for THIS viewer, so the assembler only formats
/// and labels (no arithmetic beyond percent display of server-computed
/// probabilities).
@Component
class ProposalPanelAssembler {

    private static final String STATE_FINALIZED = "FINALIZED";

    private final WebMessages messages;

    ProposalPanelAssembler(WebMessages messages) {
        this.messages = messages;
    }

    ProposalPanelView assemble(UUID teamId, UUID matchId, boolean proposalsEnabled,
            boolean viewerIsAdmin, boolean eligible, boolean windowClosed,
            ProposalInfo proposal, ZoneId venueZone) {
        if (proposal == null) {
            return new ProposalPanelView(teamId, matchId, proposalsEnabled, eligible, false,
                    false, windowClosed, null, null, null, 0, null, null, null,
                    List.of(), List.of(), List.of(), List.of(), List.of(), missingNote(
                    proposalsEnabled, viewerIsAdmin));
        }
        Map<UUID, ProposalPlayerInfo> players = proposal.strengths().stream()
                .collect(Collectors.toMap(ProposalPlayerInfo::profileId, Function.identity()));
        boolean adminAudit = viewerIsAdmin;
        boolean legacy = STATE_FINALIZED.equals(proposal.state());
        List<ProposalChipView> sideA = chips(proposal.sideA(), players);
        List<ProposalChipView> sideB = chips(proposal.sideB(), players);
        List<ProposalChipView> bench = chips(proposal.bench(), players);
        List<ProposalChipView> options = new ArrayList<>();
        options.addAll(sideA);
        options.addAll(sideB);
        options.addAll(bench);
        return new ProposalPanelView(teamId, matchId, proposalsEnabled, eligible && !legacy, true,
                legacy, windowClosed, badge(proposal, legacy),
                caption(proposal.generatedAt(), venueZone),
                seedLine(proposal, adminAudit, legacy, venueZone),
                proposal.revision(),
                proposal.totalPowerA(), proposal.totalPowerB(), proposal.totalPowerBench(),
                sideA, sideB, bench, options, balanceRows(proposal), null);
    }

    private String missingNote(boolean proposalsEnabled, boolean viewerIsAdmin) {
        return !proposalsEnabled ? null
                : messages.get(viewerIsAdmin ? "match.proposal.missing.admin"
                        : "match.proposal.missing.member");
    }

    private String badge(ProposalInfo proposal, boolean legacy) {
        if (legacy) {
            return messages.get("match.proposal.legacy");
        }
        return messages.get(proposal.adjusted() ? "match.proposal.adjusted"
                : "match.proposal.auto");
    }

    /// Member caption: the quiet date-only one-liner. Admin audit line: the
    /// generation badge text rides separately; the seed line carries the
    /// balance figure only while the strip fields are populated (power-blind
    /// drops it), and legacy records render the reduced line.
    private String caption(Instant generatedAt, ZoneId venueZone) {
        return messages.get("match.proposal.generated", dated(generatedAt, venueZone, "EEE, MMM d"));
    }

    private String seedLine(ProposalInfo proposal, boolean adminAudit, boolean legacy,
            ZoneId venueZone) {
        if (!adminAudit) {
            return null;
        }
        String captured = dated(proposal.generatedAt(), venueZone, "EEE, MMM d, HH:mm");
        if (legacy || proposal.balanceScore() == null) {
            return messages.get("match.proposal.seedLine.legacy", proposal.seed(),
                    proposal.generation(), proposal.revision(), captured);
        }
        return messages.get("match.proposal.seedLine", proposal.seed(), proposal.generation(),
                proposal.revision(), plain(proposal.balanceScore()), captured);
    }

    private List<ProposalChipView> chips(List<UUID> ids, Map<UUID, ProposalPlayerInfo> players) {
        return ids.stream().map(id -> {
            ProposalPlayerInfo player = players.get(id);
            String name = player == null ? messages.get("matches.roster.unavailable")
                    : player.fullName();
            return new ProposalChipView(id, name, player == null ? null : player.power());
        }).toList();
    }

    private List<BalanceRowView> balanceRows(ProposalInfo proposal) {
        if (proposal.balanceScore() == null) {
            return List.of();
        }
        List<BalanceRowView> rows = new ArrayList<>();
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.powerImbalance"),
                plain(proposal.powerImbalance())));
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.pairingPenalty"),
                plain(proposal.pairingPenalty())));
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.positionImbalance"),
                plain(proposal.positionImbalance())));
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.sideRotation"),
                plain(proposal.sideRotation())));
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.penaltyTotal"),
                plain(proposal.penaltyScore())));
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.balanceScore"),
                plain(proposal.balanceScore())));
        rows.add(new BalanceRowView(messages.get("match.proposal.balance.winProbabilities"),
                percent(proposal.aWins()) + " · " + percent(proposal.draw()) + " · "
                        + percent(proposal.bWins())));
        return rows;
    }

    /// Percent display of the SERVER-computed probabilities (rounding for
    /// presentation only — the numbers stay server-owned).
    private static String percent(Double probability) {
        return probability == null ? "—" : String.valueOf(Math.round(probability * 100));
    }

    private static String plain(Number value) {
        return value instanceof BigDecimal decimal ? decimal.stripTrailingZeros().toPlainString()
                : String.valueOf(value);
    }

    private String dated(Instant instant, ZoneId venueZone, String pattern) {
        return DateTimeFormatter.ofPattern(pattern).withLocale(locale()).withZone(venueZone)
                .format(instant);
    }

    private static Locale locale() {
        return LocaleContextHolder.getLocale();
    }
}
