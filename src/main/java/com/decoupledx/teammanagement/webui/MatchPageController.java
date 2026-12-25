package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.teammanagement.match.adapter.api.KickOffSlotInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.adapter.api.MatchWithTeamInfo;
import com.decoupledx.teammanagement.match.adapter.api.MyMatchesInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamDirectoryInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberPreviewInfo;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.RequestContextUtils;

@Controller
@RequiredArgsConstructor
class MatchPageController {

    private static final Set<Integer> SIZE_OPTIONS = Set.of(10, 12, 15, 18);
    private static final int MAX_LABEL_LENGTH = 60;

    private final MatchApi matchApi;
    private final TeamApi teamApi;
    private final WebMessages messages;
    private final Clock clock;

    // --- pages --------------------------------------------------------------

    @GetMapping("/matches")
    String matches(@RequestParam(required = false) List<UUID> team, HttpServletRequest request,
            Model model, RedirectAttributes redirect) {
        try {
            List<TeamDirectoryInfo> directory = teamApi.myTeamsDirectory();
            KickOffSlotInfo slots = matchApi.kickOffSlots();
            MyMatchesInfo info = matchApi.listMyMatches(team);
            populateAggregate(model, directory, info, team, slots, request);
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return "redirect:/";
        }
        return "matches";
    }

    @GetMapping("/teams/{teamId}/matches")
    String teamMatches(@PathVariable UUID teamId, HttpServletRequest request, Model model,
            RedirectAttributes redirect) {
        try {
            var team = teamApi.team(teamId);
            KickOffSlotInfo slots = matchApi.kickOffSlots();
            MyMatchesInfo info = matchApi.listMyMatches(List.of(teamId));
            model.addAttribute("teamId", team.teamId());
            model.addAttribute("teamName", team.name());
            model.addAttribute("teamLocked", true);
            model.addAttribute("isAdmin", team.viewerIsAdmin());
            populateMatches(model, info, slots, request);
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return "redirect:/teams/" + teamId;
        }
        return "matches";
    }

    private void populateAggregate(Model model, List<TeamDirectoryInfo> directory,
            MyMatchesInfo info, List<UUID> filter, KickOffSlotInfo slots,
            HttpServletRequest request) {
        List<UUID> activeFilter = filter == null ? List.of()
                : filter.stream().distinct().toList();

        model.addAttribute("teamLocked", false);
        model.addAttribute("teams", directory);
        model.addAttribute("adminTeams", directory.stream()
                .filter(TeamDirectoryInfo::admin).toList());
        model.addAttribute("activeFilter", activeFilter);
        model.addAttribute("filterChips", directory.stream()
                .map(team -> new FilterChipView(team.teamId().toString(), team.name(),
                        activeFilter.contains(team.teamId()), chipHref(activeFilter, team)))
                .toList());
        model.addAttribute("filterActive", !activeFilter.isEmpty());
        populateMatches(model, info, slots, request);
    }

    /** One chip per directory team; toggling the chip rebuilds the id list. */
    private static String chipHref(List<UUID> activeFilter, TeamDirectoryInfo team) {
        List<String> ids = new ArrayList<>(activeFilter.stream().map(UUID::toString).toList());
        boolean removing = ids.contains(team.teamId().toString());
        ids.removeIf(id -> id.equals(team.teamId().toString()));
        if (!removing) {
            ids.add(team.teamId().toString());
        }
        return ids.isEmpty() ? "/matches" : "/matches?team=" + String.join(",", ids);
    }

    private void populateMatches(Model model, MyMatchesInfo info, KickOffSlotInfo slots,
            HttpServletRequest request) {
        var flashes = RequestContextUtils.getInputFlashMap(request);
        String sizeChangeFor = flashes != null ? (String) flashes.get("sizeChangeFor") : null;
        ZoneId venueZone = venueZone(slots);
        Instant now = clock.instant();
        UUID actedOn = flashes != null ? (UUID) flashes.get("expandedMatchId") : null;
        Map<UUID, ResultInfo> resultsByMatch = matchApi
                .resultsForMatches(info.matches().stream().filter(MatchWithTeamInfo::kickedOff)
                        .map(row -> row.match().id()).toList());
        var previews = memberPreviews(info.matches());
        List<MatchCardView> upcoming = new ArrayList<>();
        List<MatchCardView> past = new ArrayList<>();
        for (MatchWithTeamInfo row : info.matches()) {
            (row.kickedOff() ? past : upcoming)
                    .add(card(row, venueZone, now, resultsByMatch.get(row.match().id()),
                            previews.getOrDefault(row.teamId(), Map.of())));
        }
        model.addAttribute("expandedMatchId", upcoming.stream()
                .filter(row -> row.id().equals(actedOn) || row.id().toString().equals(sizeChangeFor))
                .map(MatchCardView::id).findFirst().orElse(upcoming.isEmpty() ? null : upcoming.getFirst().id()));
        model.addAttribute("upcomingRows", upcoming);
        model.addAttribute("pastRows", past);
        model.addAttribute("needsMyVoteCount", info.needsMyVoteCount());
        model.addAttribute("upcomingCount", upcoming.size());
        populateForm(model, slots, venueZone, request);
    }

    private Map<UUID, Map<UUID, TeamMemberPreviewInfo>> memberPreviews(List<MatchWithTeamInfo> rows) {
        Set<UUID> profiles = rows.stream().flatMap(row -> roster(row).stream())
                .map(MatchParticipantInfo::profileId).collect(Collectors.toSet());
        return teamApi.memberPreviews(rows.stream().map(MatchWithTeamInfo::teamId).distinct().toList(), profiles)
                .stream().collect(Collectors.groupingBy(TeamMemberPreviewInfo::teamId,
                        Collectors.toMap(TeamMemberPreviewInfo::profileId, preview -> preview)));
    }

    /** The enforced-entry form facts: the day horizon, and the slot list for
     *  the draft's day (or today — the same remainingSlots computation the
     *  REST endpoint serves). */
    private void populateForm(Model model, KickOffSlotInfo slots, ZoneId venueZone,
            HttpServletRequest request) {
        var flashes = RequestContextUtils.getInputFlashMap(request);
        MatchDraft draft = flashes != null ? (MatchDraft) flashes.get("matchDraft") : null;
        model.addAttribute("slotDays", slotDays(slots, venueZone));
        String draftDay = draft != null && draft.startDate() != null ? draft.startDate() : null;
        String formTeamId = formTeamId();
        List<LocalTime> slotList = kickOffSlotsForDate(
                draftDay != null ? draftDay : formDefaultDay(venueZone), formTeamId);
        model.addAttribute("slotOptions", slotList.stream().map(LocalTime::toString).toList());
        model.addAttribute("venueZone", slots.zoneId());
        model.addAttribute("slotDaysAhead", slots.slotDaysAhead());
        model.addAttribute("kickOffHint", messages.get("match.form.kickOffHint",
                slots.times().get(0).toString(),
                slots.times().get(slots.times().size() - 1).toString()));
        List<Integer> presets = matchApi.durationPresets();
        model.addAttribute("durationPresets", presets);
        model.addAttribute("durationLabels", presets.stream()
                .collect(Collectors.toMap(minutes -> minutes, this::durationLabel)));
    }

    /** The slot endpoint's gate needs any of the viewer's teams (the slots
     *  are venue-global); the team-scoped form uses the path team. */
    private String formTeamId() {
        List<TeamDirectoryInfo> directory = teamApi.myTeamsDirectory();
        return directory.isEmpty() ? null : directory.get(0).teamId().toString();
    }

    /** Today inclusive over the configured horizon (presentation-only). */
    private List<LocalDate> slotDays(KickOffSlotInfo slots, ZoneId venueZone) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), venueZone);
        List<LocalDate> days = new ArrayList<>();
        for (int offset = 0; offset < slots.slotDaysAhead(); offset++) {
            days.add(today.plusDays(offset));
        }
        return days;
    }

    private String formDefaultDay(ZoneId venueZone) {
        return LocalDate.ofInstant(clock.instant(), venueZone).toString();
    }

    /**
     * The remaining slots for a date (the shared computation) — resolved
     * through ANY of the viewer's teams (the slots are venue-global; the
     * endpoint's gate just needs a team the caller belongs to). A member-less
     * caller never reaches the form.
     */
    private List<LocalTime> kickOffSlotsForDate(String day, String formTeamId) {
        if (formTeamId == null) {
            return List.of();
        }
        try {
            return matchApi.remainingKickOffSlots(UUID.fromString(formTeamId), day).stream()
                    .map(LocalTime::parse)
                    .toList();
        } catch (BusinessException gated) {
            return List.of();
        }
    }

    // --- creation -----------------------------------------------------------

    /**
     * ONE creation form persisting the full visible state:
     * EVERYTHING is validated before any call — a failed submit re-renders
     * the TYPED draft with per-field hints, never stored state. The server
     * resolves the kick-off instant from the enforced day+slot entry and the
     * domain re-validates authoritatively (grid + window + strict future).
     */
    @PostMapping("/matches")
    String createAggregate(@RequestParam(required = false) String startDate,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String closesPreset,
            @RequestParam(required = false) String label,
            @RequestParam(required = false) Integer requiredTeamSize,
            @RequestParam(required = false) Integer durationMinutes,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        if (teamId == null) {
            fieldErrors.put(MatchDraft.FIELD_TEAM, messages.get("error.match.teamRequired"));
        }
        Instant start = resolveStart(matchApi.kickOffSlots(), teamId, startDate, startTime,
                fieldErrors);
        validateCommon(label, requiredTeamSize, fieldErrors);
        if (!fieldErrors.isEmpty()) {
            redirect.addFlashAttribute("error", messages.get("match.create.failed"));
            redirect.addFlashAttribute("matchDraft", new MatchDraft(startDate, startTime,
                    closesPreset, label, requiredTeamSize, durationMinutes, teamId, fieldErrors));
            return redirectBack(team);
        }
        try {
            matchApi.create(teamId, start, closesPreset, trimmed(label), requiredTeamSize,
                    durationMinutes);
            redirect.addFlashAttribute("message", messages.get("match.created"));
        } catch (BusinessException exception) {
            flashCreationRejection(redirect, exception, new MatchDraft(startDate, startTime,
                    closesPreset, label, requiredTeamSize, durationMinutes, teamId,
                    rejectionHints(exception)));
        }
        return redirectBack(team);
    }

    @PostMapping("/teams/{teamId}/matches")
    String createTeamScoped(@PathVariable UUID teamId,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String closesPreset,
            @RequestParam(required = false) String label,
            @RequestParam(required = false) Integer requiredTeamSize,
            @RequestParam(required = false) Integer durationMinutes,
            RedirectAttributes redirect) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        Instant start = resolveStart(matchApi.kickOffSlots(), teamId, startDate, startTime,
                fieldErrors);
        validateCommon(label, requiredTeamSize, fieldErrors);
        if (!fieldErrors.isEmpty()) {
            redirect.addFlashAttribute("error", messages.get("match.create.failed"));
            redirect.addFlashAttribute("matchDraft", new MatchDraft(startDate, startTime,
                    closesPreset, label, requiredTeamSize, durationMinutes, teamId, fieldErrors));
            return "redirect:/teams/" + teamId + "/matches";
        }
        try {
            matchApi.create(teamId, start, closesPreset, trimmed(label), requiredTeamSize,
                    durationMinutes);
            redirect.addFlashAttribute("message", messages.get("match.created"));
        } catch (BusinessException exception) {
            flashCreationRejection(redirect, exception, new MatchDraft(startDate, startTime,
                    closesPreset, label, requiredTeamSize, durationMinutes, teamId,
                    rejectionHints(exception)));
        }
        return "redirect:/teams/" + teamId + "/matches";
    }

    /**
     * The kick-off instant from the enforced day+slot entry, resolved in the
     * VENUE zone; the server never trusts a client offset. The posted slot
     * must be one the form currently offers (defensive honesty — a raced or
     * stale slot is reported, never silently accepted); missing/invalid
     * parts report their own field.
     */
    private Instant resolveStart(KickOffSlotInfo slots, UUID teamId, String startDate,
            String startTime, Map<String, String> fieldErrors) {
        boolean datePresent = startDate != null && !startDate.isBlank();
        boolean timePresent = startTime != null && !startTime.isBlank();
        if (!datePresent) {
            fieldErrors.put(MatchDraft.FIELD_START_DATE, messages.get("error.match.startRequired"));
        }
        if (!timePresent) {
            fieldErrors.put(MatchDraft.FIELD_START_TIME, messages.get("error.match.startRequired"));
        }
        if (fieldErrors.containsKey(MatchDraft.FIELD_START_DATE)
                || fieldErrors.containsKey(MatchDraft.FIELD_START_TIME)) {
            return null;
        }
        LocalDate date = parseDate(startDate);
        if (date == null) {
            fieldErrors.put(MatchDraft.FIELD_START_DATE, messages.get("error.match.startInvalid"));
            return null;
        }
        if (teamId == null || !remainingSlotStrings(teamId, date).contains(startTime)) {
            fieldErrors.put(MatchDraft.FIELD_START_TIME,
                    messages.get("error.match.slotUnavailable"));
            return null;
        }
        return LocalDateTime.of(date, LocalTime.parse(startTime))
                .atZone(venueZone(slots)).toInstant();
    }

    /**
     * The remaining-slot list for the date via the shared computation — the
     * gate needs a team the caller belongs to; a posted non-member team
     * skips the check here and is rejected honestly by the creation gate.
     */
    private List<String> remainingSlotStrings(UUID teamId, LocalDate date) {
        try {
            return matchApi.remainingKickOffSlots(teamId, date.toString());
        } catch (BusinessException notMyTeam) {
            return List.of();
        }
    }

    private void validateCommon(String label, Integer requiredTeamSize,
            Map<String, String> fieldErrors) {
        String trimmedLabel = trimmed(label);
        if (trimmedLabel != null && trimmedLabel.length() > MAX_LABEL_LENGTH) {
            fieldErrors.put(MatchDraft.FIELD_LABEL, messages.get("error.match.labelTooLong"));
        }
        if (requiredTeamSize == null) {
            fieldErrors.put(MatchDraft.FIELD_SIZE, messages.get("error.match.sizeRequired"));
        } else if (!SIZE_OPTIONS.contains(requiredTeamSize)) {
            fieldErrors.put(MatchDraft.FIELD_SIZE, messages.get("error.match.sizeNotAllowed"));
        }
    }

    private void flashCreationRejection(RedirectAttributes redirect, BusinessException exception,
            MatchDraft draft) {
        redirect.addFlashAttribute("error", messages.errorMessage(exception));
        // The domain's authoritative rejections hint their own field: the
        // venue-zone slot/window codes mark the slot select, a raced past
        // kick-off marks the day select (render-submit clock races are the
        // only webui-reachable kickoffInPast path behind the enforced entry).
        redirect.addFlashAttribute("matchDraft", new MatchDraft(draft.startDate(),
                draft.startTime(), draft.closesPreset(), draft.label(),
                draft.requiredTeamSize(), draft.durationMinutes(), draft.teamId(),
                rejectionHints(exception)));
    }

    private Map<String, String> rejectionHints(BusinessException exception) {
        if (exception.errorCode() == ErrorCode.MATCH_KICK_OFF_NOT_ON_GRID) {
            return Map.of(MatchDraft.FIELD_START_TIME, messages.get("error.match.startNotOnGrid"));
        }
        if (exception.errorCode() == ErrorCode.MATCH_KICK_OFF_OUTSIDE_OPENING) {
            return Map.of(MatchDraft.FIELD_START_TIME,
                    messages.get("error.match.startOutsideOpening"));
        }
        if (exception.errorCode() == ErrorCode.MATCH_KICKOFF_IN_PAST) {
            return Map.of(MatchDraft.FIELD_START_DATE, messages.get("error.match.kickoffInPast"));
        }
        if (exception.errorCode() == ErrorCode.VALIDATION_FAILED
                && exception.getMessage() != null
                && exception.getMessage().startsWith("durationMinutes")) {
            return Map.of(MatchDraft.FIELD_DURATION, exception.getMessage());
        }
        return Map.of();
    }

    // --- vote / admin actions (flash redirects preserve the ?team filter) ----

    @PostMapping("/teams/{teamId}/matches/{matchId}/vote")
    String vote(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) List<UUID> team,
            @RequestParam(required = false) String back, RedirectAttributes redirect) {
        try {
            matchApi.optIn(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.voted.in"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        redirect.addFlashAttribute("expandedMatchId", matchId);
        return redirectBack(teamId, back, team);
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/opt-out")
    String optOut(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) List<UUID> team,
            @RequestParam(required = false) String back, RedirectAttributes redirect) {
        try {
            matchApi.optOut(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.voted.out"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        redirect.addFlashAttribute("expandedMatchId", matchId);
        return redirectBack(teamId, back, team);
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/team-size")
    String changeTeamSize(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) List<UUID> team,
            @RequestParam(required = false) String back, RedirectAttributes redirect) {
        String target = redirectBack(teamId, back, team);
        if (size == null) {
            redirect.addFlashAttribute("error", messages.get("error.match.sizeRequired"));
            redirect.addFlashAttribute("sizeChangeFor", matchId.toString());
            return target;
        }
        try {
            MatchInfo changed = matchApi.changeTeamSize(teamId, matchId, size);
            redirect.addFlashAttribute("message", changed.confirmed()
                    ? messages.get("match.size.changed.confirmed", size,
                            changed.participantCount(), size)
                    : messages.get("match.size.changed.reopened", size,
                            changed.participantCount(), size));
        } catch (BusinessException exception) {
            // State untouched — the row re-renders with the disclosure open,
            // the rejected radio marked and the honest inline error.
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute("sizeChangeFor", matchId.toString());
            redirect.addFlashAttribute("sizeChangeDraft", size);
            redirect.addFlashAttribute("sizeChangeError", messages.errorMessage(exception));
        }
        return target;
    }

    @PostMapping("/teams/{teamId}/matches/{matchId}/confirm")
    String confirm(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) List<UUID> team,
            @RequestParam(required = false) String back, RedirectAttributes redirect) {
        try {
            matchApi.confirm(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.confirmed"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return redirectBack(teamId, back, team);
    }

    private String redirectBack(List<UUID> team) {
        return redirectBack(null, null, team);
    }

    /** The team-scoped forms mark back=team; aggregate forms carry the filter. */
    private String redirectBack(UUID teamId, String back, List<UUID> team) {
        if ("team".equals(back) && teamId != null) {
            return "redirect:/teams/" + teamId + "/matches";
        }
        if (team == null || team.isEmpty()) {
            return "redirect:/matches";
        }
        return "redirect:/matches?team="
                + team.stream().distinct().map(UUID::toString).collect(Collectors.joining(","));
    }

    // --- card assembly ------------------------------------------------------

    private MatchCardView card(MatchWithTeamInfo row, ZoneId venueZone, Instant now,
            ResultInfo result, Map<UUID, TeamMemberPreviewInfo> previews) {
        MatchInfo match = row.match();
        boolean kickedOff = row.kickedOff();
        boolean confirmed = match.confirmed();
        boolean pastClose = !now.isBefore(match.votingClosesAt());
        List<MatchParticipantInfo> players = roster(row);
        return new MatchCardView(
                match.id(),
                match.label() == null || match.label().isBlank()
                        ? messages.get("match.label.default") : match.label(),
                statusClass(kickedOff, confirmed, pastClose),
                statusText(kickedOff, confirmed, pastClose),
                countText(match, kickedOff),
                sideText(match.requiredTeamSize()),
                row.teamId(),
                row.teamName(),
                row.isAdmin(),
                presetText(row.closesPreset()),
                meterPercent(match.participantCount(), match.requiredTeamSize()),
                match.myBallot(),
                confirmed,
                !pastClose && !kickedOff,
                kickedOff,
                scheduleView(match, venueZone),
                result == null ? null : result.scoreA(),
                result == null ? null : result.scoreB(),
                result == null ? null : sideNames(result.sideA()),
                result == null ? null : sideNames(result.sideB()),
                dateBoxDay(match.startsAt(), venueZone),
                dateBoxMonth(match.startsAt(), venueZone),
                datedTimeView(match.votingClosesAt(), venueZone),
                offsetLabel(match.votingClosesAt(), venueZone),
                players.stream().map(player -> chip(player, previews.get(player.profileId()))).toList(),
                messages.get(kickedOff ? "matches.hero.roster" : "matches.roster.who", players.size()));
    }

    private String sideNames(List<ResultParticipantInfo> side) {
        return side.stream().map(ResultParticipantInfo::fullName)
                .collect(Collectors.joining(", "));
    }

    /**
     * The result-entry disclosure (admins only, kicked-off matches): the
     * server-side draft of the failed submit rides the redirect.
     */
    @PostMapping("/teams/{teamId}/matches/{matchId}/result")
    String recordResult(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) Integer scoreA,
            @RequestParam(required = false) Integer scoreB,
            @RequestParam(required = false) List<UUID> sideA,
            @RequestParam(required = false) List<UUID> sideB,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect) {
        try {
            matchApi.recordResult(teamId, matchId, scoreA, scoreB, sideA, sideB);
            redirect.addFlashAttribute("message", messages.get("match.result.recorded"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute("resultDraft", new ResultDraft(matchId,
                    scoreA == null ? null : scoreA.toString(),
                    scoreB == null ? null : scoreB.toString(),
                    sideA == null ? List.of() : sideA.stream().map(UUID::toString).toList(),
                    sideB == null ? List.of() : sideB.stream().map(UUID::toString).toList(),
                    Map.of()));
        }
        return redirectBack(teamId, back, team);
    }

    /** "1 h" / "1.5 h" / "2 h" … — the whole/half-hour preset formatting. */
    private String durationLabel(int minutes) {
        if (minutes % 60 == 0) {
            return messages.get("match.duration.hours", minutes / 60);
        }
        return messages.get("match.duration.halfHours", minutes / 60.0);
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

    /** The preset's display text, resolved from the stored enum value. */
    private String presetText(String closesPreset) {
        try {
            return switch (MatchClosePresetKind.valueOf(closesPreset)) {
                case KICKOFF -> messages.get("match.close.atKickoff");
                case ONE_HOUR -> messages.get("match.close.hBefore", 1);
                case TWO_HOURS -> messages.get("match.close.hBefore", 2);
                case SIX_HOURS -> messages.get("match.close.hBefore", 6);
                case TWENTY_FOUR_HOURS -> messages.get("match.close.hBefore", 24);
            };
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static int meterPercent(int participantCount, int requiredTeamSize) {
        if (requiredTeamSize <= 0) {
            return 0;
        }
        return Math.min(100, participantCount * 100 / requiredTeamSize);
    }

    private static List<MatchParticipantInfo> roster(MatchWithTeamInfo row) {
        return row.match().participants() == null ? row.liveRoster() : row.match().participants();
    }

    private ParticipantChipView chip(MatchParticipantInfo participant, TeamMemberPreviewInfo preview) {
        String labels = preview == null ? "" : preview.preferredPositions().stream()
                .map(role -> messages.get("position." + role.name().toLowerCase(Locale.ROOT)))
                .collect(Collectors.joining(", "));
        String name = participant.fullName() == null
                ? messages.get("matches.roster.unavailable") : participant.fullName();
        return new ParticipantChipView(participant.profileId(), name,
                preview != null, preview == null ? null : preview.photoPath(), labels);
    }

    // --- the page's own JSON surface (session chain) -------------------------

    /**
     * The remaining kick-off slots for the form's auto-refetch: the
     * session-chain counterpart of the JWT REST endpoint — the
     * browser's fetch sends the session cookie, not a Bearer token. The SAME
     * domain check and shared slot computation serve both (no duplicated
     * logic); a bare JSON array of HH:mm strings. The library's
     * ProblemDetail advice is scoped to @RestController beans, so this
     * view controller maps its own honest JSON error (the code's HTTP
     * status + code name + translated message).
     */
    @GetMapping("/teams/{teamId}/kick-off-slots")
    @ResponseBody
    ResponseEntity<?> kickOffSlots(@PathVariable UUID teamId,
            @RequestParam(required = false) String date) {
        try {
            return ResponseEntity.ok(matchApi.remainingKickOffSlots(teamId, date));
        } catch (BusinessException exception) {
            return ResponseEntity.status(exception.errorCode().httpStatus())
                    .body(Map.of("title", exception.errorCode().name(),
                            "message", messages.errorMessage(exception)));
        }
    }

    private MatchTimeView timeView(Instant instant, ZoneId venueZone) {
        String display = DateTimeFormatter.ofPattern("HH:mm")
                .withLocale(locale())
                .withZone(venueZone)
                .format(instant);
        return new MatchTimeView(instant.toString(), display);
    }

    private MatchScheduleView scheduleView(MatchInfo match, ZoneId venueZone) {
        Instant start = match.startsAt();
        Instant end = match.matchEndInstant();
        boolean sameDate = LocalDate.ofInstant(start, venueZone)
                .equals(LocalDate.ofInstant(end, venueZone));
        return new MatchScheduleView(
                datedTimeView(start, venueZone),
                sameDate ? timeView(end, venueZone) : datedTimeView(end, venueZone),
                offsetLabel(start, venueZone), offsetLabel(end, venueZone));
    }

    private MatchTimeView datedTimeView(Instant instant, ZoneId venueZone) {
        String date = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
                .withLocale(locale())
                .withZone(venueZone)
                .format(instant);
        return new MatchTimeView(instant.toString(), date + ", "
                + timeView(instant, venueZone).display());
    }

    private String offsetLabel(Instant instant, ZoneId venueZone) {
        return DateTimeFormatter.ofPattern("O", Locale.ENGLISH)
                .withZone(venueZone)
                .format(instant)
                .replace("GMT", "UTC");
    }

    /** The compact row's date box (day-of-month + short month, venue zone). */
    private String dateBoxDay(Instant instant, ZoneId venueZone) {
        return DateTimeFormatter.ofPattern("d").withLocale(locale()).withZone(venueZone)
                .format(instant);
    }

    private String dateBoxMonth(Instant instant, ZoneId venueZone) {
        return DateTimeFormatter.ofPattern("MMM").withLocale(locale()).withZone(venueZone)
                .format(instant);
    }

    private static ZoneId venueZone(KickOffSlotInfo slots) {
        return ZoneId.of(slots.zoneId());
    }

    private static String trimmed(String label) {
        return label == null ? null : label.strip();
    }

    private static Locale locale() {
        return LocaleContextHolder.getLocale();
    }

    private static LocalDate parseDate(String raw) {
        try {
            return LocalDate.parse(raw);
        } catch (java.time.format.DateTimeParseException notADate) {
            return null;
        }
    }
}
