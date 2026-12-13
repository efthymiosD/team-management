package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.RequestContextUtils;

/**
 * The dedicated matches page (approved mockups §1–§6): vertical card list
 * with the status-pill taxonomy, the vote affordances, the admin creation
 * form (ONE form, all-or-nothing, flash-carried draft) and the admin
 * size-change + manual-confirm controls. Consumes the match + team module
 * APIs; business errors surface as translated flashes (WebMessages).
 */
@Controller
@RequiredArgsConstructor
class MatchPageController {

    private static final Set<Integer> SIZE_OPTIONS = Set.of(10, 12, 15, 18);
    private static final int MAX_SHOWN_PARTICIPANTS = 4;
    private static final int MAX_LABEL_LENGTH = 60;

    private final MatchApi matchApi;
    private final TeamApi teamApi;
    private final WebMessages messages;
    private final Clock clock;

    @GetMapping("/teams/{teamId}/matches")
    String matches(@PathVariable UUID teamId, HttpServletRequest request, Model model,
            RedirectAttributes redirect) {
        try {
            var team = teamApi.team(teamId);
            // The size-change failure flashes ride this redirect-back GET: the
            // rejected draft marks its radio and the disclosure re-opens. The
            // INPUT flash map (pre-handler) is the source here — the model
            // merge happens only later, at render time.
            var flashes = RequestContextUtils.getInputFlashMap(request);
            String sizeChangeFor = flashes != null ? (String) flashes.get("sizeChangeFor") : null;
            Integer sizeChangeDraft =
                    flashes != null ? (Integer) flashes.get("sizeChangeDraft") : null;
            List<MatchCardView> cards = matchApi.list(teamId).stream()
                    .map(match -> card(match, sizeChangeFor, sizeChangeDraft))
                    .toList();
            model.addAttribute("teamId", team.teamId());
            model.addAttribute("teamName", team.name());
            model.addAttribute("isAdmin", team.viewerIsAdmin());
            model.addAttribute("matches", cards);
            model.addAttribute("upcomingCount", cards.stream()
                    .filter(card -> !card.kickedOff()).count());
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return "redirect:/";
        }
        return "matches";
    }

    /**
     * ONE creation form persisting the full visible state (owner rule):
     * EVERYTHING is validated before any call — a failed submit re-renders
     * the TYPED draft with per-field hints, never stored state.
     */
    @PostMapping("/teams/{teamId}/matches")
    String create(@PathVariable UUID teamId,
            @RequestParam(required = false) String startsAt,
            @RequestParam(required = false) String closesAt,
            @RequestParam(required = false) String label,
            @RequestParam(required = false) Integer requiredTeamSize,
            RedirectAttributes redirect) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        boolean startPresent = startsAt != null && !startsAt.isBlank();
        Instant start = parseInstant(startsAt);
        if (!startPresent) {
            fieldErrors.put(MatchDraft.FIELD_STARTS_AT, messages.get("error.match.startRequired"));
        } else if (start == null) {
            fieldErrors.put(MatchDraft.FIELD_STARTS_AT, messages.get("error.match.startInvalid"));
        } else {
            // Owner direction: kick-off aligns with the reservation options —
            // whole or half hours (webui input bound; the REST API stays
            // liberal). Venue opening times are explicitly DEFERRED.
            // Whole/half hours are exactly the instants whose epoch seconds
            // are multiples of 1800 (:30 is 1800 s after :00).
            if (Math.floorMod(start.getEpochSecond(), 1800) != 0) {
                fieldErrors.put(MatchDraft.FIELD_STARTS_AT,
                        messages.get("error.match.startGranularity"));
            }
        }
        boolean closePresent = closesAt != null && !closesAt.isBlank();
        Instant close = parseInstant(closesAt);
        if (closePresent && close == null) {
            fieldErrors.put(MatchDraft.FIELD_CLOSES_AT, messages.get("error.match.closesInvalid"));
        } else if (close != null && start != null && close.isAfter(start)) {
            fieldErrors.put(MatchDraft.FIELD_CLOSES_AT, messages.get(
                    "error.match.deadlineAfterStart", kickOffDisplay(start)));
        }
        String trimmedLabel = label == null ? null : label.strip();
        if (trimmedLabel != null && trimmedLabel.length() > MAX_LABEL_LENGTH) {
            fieldErrors.put(MatchDraft.FIELD_LABEL, messages.get("error.match.labelTooLong"));
        }
        if (requiredTeamSize == null) {
            fieldErrors.put(MatchDraft.FIELD_SIZE, messages.get("error.match.sizeRequired"));
        } else if (!SIZE_OPTIONS.contains(requiredTeamSize)) {
            fieldErrors.put(MatchDraft.FIELD_SIZE, messages.get("error.match.sizeNotAllowed"));
        }
        if (!fieldErrors.isEmpty()) {
            redirect.addFlashAttribute("error", messages.get("match.create.failed"));
            redirect.addFlashAttribute("matchDraft", new MatchDraft(startsAt, closesAt, label,
                    requiredTeamSize, fieldErrors));
            return "redirect:/teams/" + teamId + "/matches";
        }
        try {
            matchApi.create(teamId, start, close, trimmedLabel, requiredTeamSize);
            redirect.addFlashAttribute("message", messages.get("match.created"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute("matchDraft", new MatchDraft(startsAt, closesAt, label,
                    requiredTeamSize, Map.of()));
        }
        return "redirect:/teams/" + teamId + "/matches";
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/vote")
    String vote(@PathVariable UUID teamId, @PathVariable UUID matchId,
            RedirectAttributes redirect) {
        try {
            matchApi.optIn(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.voted.in"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return "redirect:/teams/" + teamId + "/matches";
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/opt-out")
    String optOut(@PathVariable UUID teamId, @PathVariable UUID matchId,
            RedirectAttributes redirect) {
        try {
            matchApi.optOut(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.voted.out"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return "redirect:/teams/" + teamId + "/matches";
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/team-size")
    String changeTeamSize(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) Integer size, RedirectAttributes redirect) {
        if (size == null) {
            redirect.addFlashAttribute("error", messages.get("error.match.sizeRequired"));
            redirect.addFlashAttribute("sizeChangeFor", matchId.toString());
            return "redirect:/teams/" + teamId + "/matches";
        }
        try {
            MatchInfo changed = matchApi.changeTeamSize(teamId, matchId, size);
            redirect.addFlashAttribute("message", changed.confirmed()
                    ? messages.get("match.size.changed.confirmed", size,
                            changed.participantCount(), size)
                    : messages.get("match.size.changed.reopened", size,
                            changed.participantCount(), size));
        } catch (BusinessException exception) {
            // State untouched — the card re-renders with the disclosure open,
            // the rejected radio marked and the honest inline error (design D-D1).
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute("sizeChangeFor", matchId.toString());
            redirect.addFlashAttribute("sizeChangeDraft", size);
            redirect.addFlashAttribute("sizeChangeError", messages.errorMessage(exception));
        }
        return "redirect:/teams/" + teamId + "/matches";
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/confirm")
    String confirm(@PathVariable UUID teamId, @PathVariable UUID matchId,
            RedirectAttributes redirect) {
        try {
            matchApi.confirm(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.confirmed"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return "redirect:/teams/" + teamId + "/matches";
    }

    // --- card assembly ------------------------------------------------------

    private MatchCardView card(MatchInfo match, String sizeChangeFor, Integer sizeChangeDraft) {
        // The pill branches on the STATE, never on votingOpen alone (design D-B).
        boolean kickedOff = !clock.instant().isBefore(match.startsAt());
        boolean confirmed = match.confirmed();
        boolean pastClose = !clock.instant().isBefore(match.votingClosesAt());
        boolean closesAtKickOff = match.votingClosesAt().equals(match.startsAt());
        return new MatchCardView(
                match.id(),
                match.label() == null || match.label().isBlank()
                        ? messages.get("match.label.default") : match.label(),
                statusClass(kickedOff, confirmed, pastClose),
                statusText(kickedOff, confirmed, pastClose),
                countText(match, kickedOff),
                sideText(match.requiredTeamSize()),
                match.myBallot(),
                confirmed,
                match.votingOpen(),
                pastClose,
                kickedOff,
                closesAtKickOff,
                timeView(match.startsAt()),
                timeView(match.votingClosesAt()),
                participants(match),
                moreCount(match),
                match.requiredTeamSize(),
                checkedSize(match, sizeChangeFor, sizeChangeDraft),
                confirmLabel(match, kickedOff, confirmed));
    }

    private static String statusClass(boolean kickedOff, boolean confirmed, boolean pastClose) {
        if (kickedOff) {
            return "status-started";
        }
        if (confirmed) {
            return "status-confirmed";
        }
        if (pastClose) {
            return "status-closed";
        }
        return "status-open";
    }

    private String statusText(boolean kickedOff, boolean confirmed, boolean pastClose) {
        if (kickedOff) {
            return messages.get("match.status.started");
        }
        if (confirmed) {
            return messages.get("match.status.confirmed");
        }
        if (pastClose) {
            return messages.get("match.status.closed");
        }
        return messages.get("match.status.open");
    }

    private String countText(MatchInfo match, boolean kickedOff) {
        return kickedOff
                ? messages.get("match.count.frozen", match.participantCount())
                : messages.get("match.count.quorum", match.participantCount(),
                        match.requiredTeamSize());
    }

    private String sideText(int requiredTeamSize) {
        return switch (requiredTeamSize) {
            case 10 -> messages.get("match.side.5v5");
            case 12 -> messages.get("match.side.6v6");
            default -> messages.get("match.side.tournament");
        };
    }

    private List<ParticipantChipView> participants(MatchInfo match) {
        if (match.participants() == null) {
            return null;
        }
        return match.participants().stream().map(this::chip).toList();
    }

    private ParticipantChipView chip(MatchParticipantInfo participant) {
        String date = DateTimeFormatter.ofPattern("d MMM")
                .withLocale(locale())
                .withZone(ZoneOffset.UTC)
                .format(participant.votedAt());
        return new ParticipantChipView(participant.fullName(),
                messages.get("match.participant.voted", date));
    }

    private Integer moreCount(MatchInfo match) {
        List<MatchParticipantInfo> participants = match.participants();
        if (participants == null || participants.size() <= MAX_SHOWN_PARTICIPANTS) {
            return null;
        }
        return participants.size() - MAX_SHOWN_PARTICIPANTS;
    }

    /** The rejected draft marks its radio; otherwise the current size is marked. */
    private static int checkedSize(MatchInfo match, String sizeChangeFor,
            Integer sizeChangeDraft) {
        if (sizeChangeFor != null && sizeChangeFor.equals(match.id().toString())
                && sizeChangeDraft != null) {
            return sizeChangeDraft;
        }
        return match.requiredTeamSize();
    }

    /** Absent once confirmed or kicked off — a satisfied affordance is not rendered. */
    private String confirmLabel(MatchInfo match, boolean kickedOff, boolean confirmed) {
        if (kickedOff || confirmed) {
            return null;
        }
        return messages.get("match.admin.confirm", match.participantCount(),
                match.requiredTeamSize());
    }

    private MatchTimeView timeView(Instant instant) {
        String display = DateTimeFormatter
                .ofPattern("EEE d MMM yyyy, HH:mm 'UTC'")
                .withLocale(locale())
                .withZone(ZoneOffset.UTC)
                .format(instant);
        return new MatchTimeView(instant.toString(), display);
    }

    private String kickOffDisplay(Instant instant) {
        return timeView(instant).display();
    }

    private static Locale locale() {
        return LocaleContextHolder.getLocale();
    }

    /**
     * The posted datetime: offset-bearing ISO (JS) or — the no-JS fallback —
     * an offset-less value INTERPRETED AS UTC (persistent hint); anything else
     * fails parsing and the caller reports the field.
     */
    private static Instant parseInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeParseException notOffsetBearing) {
            try {
                return LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException notADate) {
                return null;
            }
        }
    }
}
