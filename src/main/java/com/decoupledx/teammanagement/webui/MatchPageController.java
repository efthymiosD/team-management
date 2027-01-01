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
import com.decoupledx.teammanagement.matchsides.adapter.api.MatchSidesApi;
import com.decoupledx.teammanagement.matchsides.adapter.api.ProposalInfo;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamDirectoryInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberPreviewInfo;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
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

    private static final int MAX_LABEL_LENGTH = 60;
    private static final String PROPOSAL_SWAP_DRAFT = "proposalSwapDraft";

    // The lifecycle/ballot wire values (match module api strings) as named
    // constants — the webui never imports the package-private domain enums.
    private static final String STATUS_DRAFT = "DRAFT";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String BALLOT_OPEN = "OPEN";
    private static final String BALLOT_SOFT_LOCKED = "SOFT_LOCKED";
    private static final String BALLOT_CLOSED = "CLOSED";

    private final MatchApi matchApi;
    private final MatchSidesApi matchSides;
    private final TeamApi teamApi;
    private final SeasonApi seasons;
    private final ProposalPanelAssembler proposalPanels;
    private final WebMessages messages;
    private final Clock clock;

    /** The app-level proposal flag (the rev10-approved webui mechanism). */
    @Value("${app.features.proposals-enabled}")
    private boolean proposalsEnabled;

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
        ResultDraft resultDraft = flashes != null ? (ResultDraft) flashes.get("resultDraft") : null;
        ZoneId venueZone = venueZone(slots);
        Instant now = clock.instant();
        UUID actedOn = flashes != null ? (UUID) flashes.get("expandedMatchId") : null;
        List<MatchWithTeamInfo> kickedOffRows = info.matches().stream()
                .filter(MatchWithTeamInfo::kickedOff).toList();
        Map<UUID, ResultInfo> resultsByMatch = matchApi
                .resultsForMatches(kickedOffRows.stream().map(row -> row.match().id()).toList());
        var previews = memberPreviews(info.matches());
        Map<UUID, List<TeamMemberInfo>> membersByTeam =
                adminMembers(info.matches(), kickedOffRows, resultsByMatch, now);
        Map<UUID, ProposalInfo> proposalsByMatch = readProposals(info.matches(), now);
        Map<UUID, Integer> seasonSequences =
                seasonSequences(kickedOffRows, resultsByMatch, membersByTeam);
        List<MatchCardView> upcoming = new ArrayList<>();
        List<MatchCardView> past = new ArrayList<>();
        for (MatchWithTeamInfo row : info.matches()) {
            UUID matchId = row.match().id();
            ResultDraft draft = resultDraft != null && matchId.equals(resultDraft.matchId())
                    ? resultDraft : null;
            (row.kickedOff() ? past : upcoming)
                    .add(card(row, venueZone, now, resultsByMatch.get(matchId),
                            previews.getOrDefault(row.teamId(), Map.of()),
                            membersByTeam.getOrDefault(row.teamId(), List.of()),
                            proposalsByMatch.get(matchId), draft,
                            seasonSequenceFor(seasonSequences, resultsByMatch.get(matchId))));
        }
        model.addAttribute("expandedMatchId", upcoming.stream()
                .filter(row -> row.id().equals(actedOn) || row.id().toString().equals(sizeChangeFor))
                .map(MatchCardView::id).findFirst().orElse(upcoming.isEmpty() ? null : upcoming.getFirst().id()));
        model.addAttribute("upcomingRows", upcoming);
        model.addAttribute("pastRows", past);
        model.addAttribute("needsMyVoteCount", info.needsMyVoteCount());
        model.addAttribute("upcomingCount", upcoming.size());
        model.addAttribute("scoreMax", Integer.MAX_VALUE);
        populateForm(model, slots, venueZone, request);
    }

    /**
     * ONE proposal read per upcoming closed row (the committed-freeze window
     * where proposals live) plus one per kicked-off row (the window-closed /
     * legacy rendering and the result-entry prefill) — bounded by the page's
     * row count (plan OQ-3; the kicked-off extension serves REQ-11 prefill).
     */
    private Map<UUID, ProposalInfo> readProposals(List<MatchWithTeamInfo> rows, Instant now) {
        Map<UUID, ProposalInfo> proposals = new LinkedHashMap<>();
        for (MatchWithTeamInfo row : rows) {
            if (STATUS_CANCELLED.equals(row.match().status())) {
                continue;
            }
            boolean wanted = row.kickedOff()
                    || (ballotClosedFor(row.match(), row.kickedOff(), now));
            if (!wanted) {
                continue;
            }
            try {
                proposals.put(row.match().id(),
                        matchSides.proposal(row.teamId(), row.match().id()));
            } catch (BusinessException missing) {
                // Missing proposal (or an honest membership conflict) — the
                // panel renders its missing/quiet state without one.
                            }
        }
        return proposals;
    }

    /** The result's season stamp sequence (looked up by SEASON id, not the
     *  match id). */
    private static Integer seasonSequenceFor(Map<UUID, Integer> seasonSequences,
            ResultInfo result) {
        return result == null ? null : seasonSequences.get(result.seasonId());
    }

    /** The display-closed ballot state (the DB column or a passed close). */
    private boolean ballotClosedFor(MatchInfo match, boolean kickedOff, Instant now) {
        boolean pastClose = !now.isBefore(match.votingClosesAt());
        return BALLOT_CLOSED.equals(match.ballotState()) || (!kickedOff && pastClose);
    }

    /**
     * The team members behind the two admin disclosures: the fill-in
     * candidates (CLOSED still-DRAFT matches) and the result-entry
     * replacement candidates (kicked-off rows) — ONE read per team, only
     * when the disclosure will actually render.
     */
    private Map<UUID, List<TeamMemberInfo>> adminMembers(List<MatchWithTeamInfo> rows,
            List<MatchWithTeamInfo> kickedOffRows, Map<UUID, ResultInfo> resultsByMatch,
            Instant now) {
        Set<UUID> teamIds = new HashSet<>();
        for (MatchWithTeamInfo row : rows) {
            if (!row.isAdmin()) {
                continue;
            }
            if (row.kickedOff()
                    || (!STATUS_CANCELLED.equals(row.match().status())
                        && STATUS_DRAFT.equals(row.match().status())
                        && ballotClosedFor(row.match(), false, now))) {
                teamIds.add(row.teamId());
            }
        }
        Map<UUID, List<TeamMemberInfo>> members = new LinkedHashMap<>();
        for (UUID teamId : teamIds) {
            try {
                members.put(teamId, teamApi.team(teamId).members());
            } catch (BusinessException vanished) {
                members.put(teamId, List.of());
            }
        }
        return members;
    }

    /** seasonId → sequence for the recorded rows' season stamps (one read
     *  per team whose admin sees a recorded result). */
    private Map<UUID, Integer> seasonSequences(List<MatchWithTeamInfo> kickedOffRows,
            Map<UUID, ResultInfo> resultsByMatch, Map<UUID, List<TeamMemberInfo>> membersByTeam) {
        Set<UUID> teamIds = kickedOffRows.stream()
                .filter(row -> resultsByMatch.containsKey(row.match().id()))
                .filter(row -> !membersByTeam.getOrDefault(row.teamId(), List.of()).isEmpty()
                        || row.isAdmin())
                .map(MatchWithTeamInfo::teamId).collect(Collectors.toSet());
        Map<UUID, Integer> sequences = new LinkedHashMap<>();
        for (UUID teamId : teamIds) {
            try {
                seasons.seasons(teamId).forEach(season ->
                        sequences.put(season.seasonId(), season.sequence()));
            } catch (BusinessException gated) {
                // A non-member (or vanished team) simply renders no stamp.
                            }
        }
        return sequences;
    }

    private Map<UUID, Map<UUID, TeamMemberPreviewInfo>> memberPreviews(List<MatchWithTeamInfo> rows) {
        Set<UUID> profiles = rows.stream()
                .flatMap(row -> (row.kickedOff() ? roster(row) : row.match().voters()).stream())
                .map(MatchParticipantInfo::profileId).collect(Collectors.toSet());
        if (profiles.isEmpty()) {
            return Map.of();
        }
        return teamApi.memberPreviews(rows.stream().map(MatchWithTeamInfo::teamId).distinct().toList(), profiles)
                .stream().collect(Collectors.groupingBy(TeamMemberPreviewInfo::teamId,
                        Collectors.toMap(TeamMemberPreviewInfo::profileId, preview -> preview)));
    }

    // --- enforced-entry form facts: the day horizon, and the slot list for
    //     the draft's day (or today — the same remainingSlots computation
    //     the REST endpoint serves).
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
        // The voters bar's thresholds + the creation one-liner's presets
        // (the form has NO size field — the ballot resolves the size).
        List<Integer> ballotPresets = matchApi.ballotPresets();
        model.addAttribute("ballotPresets", ballotPresets);
        model.addAttribute("reservedBallotPresets", matchApi.reservedBallotPresets());
        model.addAttribute("sizeResolvedLine", messages.get("match.form.sizeResolved",
                presetList(ballotPresets, true)));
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

    /// ONE creation form persisting the full visible state:
    /// EVERYTHING is validated before any call — a failed submit re-renders
    /// the TYPED draft with per-field hints, never stored state. The ballot
    /// resolves the size — there is no size input to post.
    @PostMapping("/matches")
    String createAggregate(@RequestParam(required = false) String startDate,
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String closesPreset,
            @RequestParam(required = false) String label,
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
        validateCommon(label, fieldErrors);
        if (!fieldErrors.isEmpty()) {
            redirect.addFlashAttribute("error", messages.get("match.create.failed"));
            redirect.addFlashAttribute("matchDraft", new MatchDraft(startDate, startTime,
                    closesPreset, label, durationMinutes, teamId, fieldErrors));
            return redirectBack(team);
        }
        try {
            matchApi.create(teamId, start, closesPreset, trimmed(label), durationMinutes);
            redirect.addFlashAttribute("message", messages.get("match.created"));
        } catch (BusinessException exception) {
            flashCreationRejection(redirect, exception, new MatchDraft(startDate, startTime,
                    closesPreset, label, durationMinutes, teamId,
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
            @RequestParam(required = false) Integer durationMinutes,
            RedirectAttributes redirect) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        Instant start = resolveStart(matchApi.kickOffSlots(), teamId, startDate, startTime,
                fieldErrors);
        validateCommon(label, fieldErrors);
        if (!fieldErrors.isEmpty()) {
            redirect.addFlashAttribute("error", messages.get("match.create.failed"));
            redirect.addFlashAttribute("matchDraft", new MatchDraft(startDate, startTime,
                    closesPreset, label, durationMinutes, teamId, fieldErrors));
            return "redirect:/teams/" + teamId + "/matches";
        }
        try {
            matchApi.create(teamId, start, closesPreset, trimmed(label), durationMinutes);
            redirect.addFlashAttribute("message", messages.get("match.created"));
        } catch (BusinessException exception) {
            flashCreationRejection(redirect, exception, new MatchDraft(startDate, startTime,
                    closesPreset, label, durationMinutes, teamId,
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

    private void validateCommon(String label, Map<String, String> fieldErrors) {
        String trimmedLabel = trimmed(label);
        if (trimmedLabel != null && trimmedLabel.length() > MAX_LABEL_LENGTH) {
            fieldErrors.put(MatchDraft.FIELD_LABEL, messages.get("error.match.labelTooLong"));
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
                draft.durationMinutes(), draft.teamId(),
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

    @PostMapping("/teams/{teamId}/matches/{matchId}/cancel")
    String cancel(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) List<UUID> team,
            @RequestParam(required = false) String back, RedirectAttributes redirect) {
        try {
            matchApi.cancel(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.cancelled"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return redirectBack(teamId, back, team);
    }

    /** The admin fill-in confirm (a CLOSED still-DRAFT match): non-voting
     *  teammates + guests until the roster equals exactly one active preset
     *  — ONE all-or-nothing POST; the domain rejects any other total
     *  honestly. */
    @PostMapping("/teams/{teamId}/matches/{matchId}/confirm")
    String confirm(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) List<UUID> additionalMembers,
            @RequestParam(required = false) Integer guests,
            @RequestParam(required = false) List<UUID> team,
            @RequestParam(required = false) String back, RedirectAttributes redirect) {
        try {
            matchApi.confirm(teamId, matchId,
                    additionalMembers == null ? List.of() : additionalMembers,
                    guests == null ? 0 : guests);
            redirect.addFlashAttribute("message", messages.get("match.confirmed"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        redirect.addFlashAttribute("expandedMatchId", matchId);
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
            ResultInfo result, Map<UUID, TeamMemberPreviewInfo> previews,
            List<TeamMemberInfo> adminCandidates, ProposalInfo proposal, ResultDraft draft,
            Integer seasonSequence) {
        MatchInfo match = row.match();
        boolean kickedOff = row.kickedOff();
        boolean confirmed = match.confirmed();
        boolean cancelled = STATUS_CANCELLED.equals(match.status());
        boolean played = STATUS_COMPLETED.equals(match.status());
        boolean pastClose = !now.isBefore(match.votingClosesAt());
        boolean softLocked = BALLOT_SOFT_LOCKED.equals(match.ballotState());
        // The DISPLAY-closed state: the DB column flips when the close
        // worker ticks, so a passed close instant is closed for rendering
        // too (the honest pill never waits for the scheduler beat).
        boolean ballotClosed = BALLOT_CLOSED.equals(match.ballotState())
                || (!kickedOff && pastClose);
        String status = match.status();
        List<MatchParticipantInfo> voters = match.voters();
        List<MatchParticipantInfo> players = roster(row);
        List<Integer> presets = matchApi.ballotPresets();
        int largestActive = presets.isEmpty() ? 0 : presets.getLast();
        int smallest = presets.isEmpty() ? 0 : presets.getFirst();
        int largestMet = largestMet(presets, match.participantCount());
        String countdown = countdownText(match, kickedOff, cancelled, ballotClosed, now);
        List<VoterView> voterViews = kickedOff || cancelled ? List.of()
                : voterViews(voters, previews, largestMet, venueZone, now);
        MeterView meter = kickedOff || cancelled || ballotClosed ? null
                : meterView(match, presets, largestActive);
        return new MatchCardView(
                match.id(),
                match.label() == null || match.label().isBlank()
                        ? messages.get("match.label.default") : match.label(),
                statusClass(kickedOff, confirmed, cancelled, played, ballotClosed, softLocked),
                statusText(kickedOff, confirmed, cancelled, played, ballotClosed, softLocked),
                countText(match, kickedOff, cancelled, confirmed, ballotClosed, smallest),
                sideText(match.confirmedSize()),
                row.teamId(),
                row.teamName(),
                row.isAdmin(),
                presetText(row.closesPreset()),
                meter,
                match.myBallot(),
                confirmed,
                windowOpen(status, match.ballotState(), kickedOff, pastClose),
                kickedOff,
                cancelled,
                played,
                ballotClosed,
                scheduleView(match, venueZone),
                result == null ? null : result.scoreA(),
                result == null ? null : result.scoreB(),
                result == null ? null : sideNames(result.sideA()),
                result == null ? null : sideNames(result.sideB()),
                dateBoxDay(match.startsAt(), venueZone),
                dateBoxMonth(match.startsAt(), venueZone),
                datedTimeView(match.votingClosesAt(), venueZone),
                offsetLabel(match.votingClosesAt(), venueZone),
                countdown,
                bannerText(match.ballotState(), kickedOff, cancelled, ballotClosed),
                hint(match, kickedOff, confirmed, cancelled, played, smallest,
                        venueZone, ballotClosed),
                meterRowText(match, kickedOff, cancelled, confirmed, ballotClosed,
                        presets, smallest, largestActive, largestMet),
                meterSideText(confirmed, sideText(match.confirmedSize()), countdown, presets),
                voterViews,
                votersCaption(kickedOff, ballotClosed, voterViews.size()),
                queueStripText(match, kickedOff, cancelled, ballotClosed, largestMet),
                kickedOff
                        ? players.stream().map(player -> chip(player, previews.get(player.profileId()))).toList()
                        : null,
                messages.get(kickedOff ? "matches.hero.roster" : "matches.roster.who", players.size()),
                fillInView(row, match, kickedOff, cancelled, ballotClosed, adminCandidates),
                proposalPanel(row, match, kickedOff, cancelled, played, ballotClosed,
                        proposal, venueZone),
                resultEntry(row, match, kickedOff, cancelled, result, proposal, draft,
                        adminCandidates, venueZone, now,
                        result == null ? null : seasonSequence));
    }

    /**
     * The proposal panel (approved §1.1–1.3/§1.7/§1.8): inside the
     * UPCOMING-match disclosure whenever the roster freeze is committed (the
     * only window where a proposal can exist), and on kicked-off rows when a
     * proposal was actually read (window-closed / legacy read-only states).
     * Controls eligibility: team admin + proposals enabled + committed
     * freeze + no recorded result, and never on kicked-off rows (the
     * approved design keeps those rows' admin area for the result flow).
     */
    private ProposalPanelView proposalPanel(MatchWithTeamInfo row, MatchInfo match,
            boolean kickedOff, boolean cancelled, boolean played, boolean ballotClosed,
            ProposalInfo proposal, ZoneId venueZone) {
        if (cancelled) {
            return null;
        }
        if (kickedOff) {
            if (proposal == null) {
                return null;
            }
            return proposalPanels.assemble(row.teamId(), match.id(), proposalsEnabled,
                    row.isAdmin(), false, played, proposal, venueZone);
        }
        if (!ballotClosed) {
            return null;
        }
        boolean eligible = row.isAdmin() && proposalsEnabled && !played
                && BALLOT_CLOSED.equals(match.ballotState());
        return proposalPanels.assemble(row.teamId(), match.id(), proposalsEnabled,
                row.isAdmin(), eligible, played, proposal, venueZone);
    }

    /// The bar renders while the ballot can still move (OPEN/SOFT_LOCKED) —
    /// CLOSED panels restate the close and CONFIRMED panels the resolved size.
    private MeterView meterView(MatchInfo match, List<Integer> presets, int largestActive) {
        if (largestActive <= 0) {
            return null;
        }
        int count = match.participantCount();
        List<MeterTickView> ticks = new ArrayList<>();
        for (Integer preset : presets) {
            ticks.add(new MeterTickView(preset, preset * 100 / largestActive,
                    count >= preset, preset.equals(largestActive)));
        }
        String metSegments = ticks.stream()
                .map(tick -> messages.get(tick.met() ? "match.meter.srMet" : "match.meter.srNotMet",
                        tick.players()))
                .collect(Collectors.joining("; "));
        return new MeterView(meterPercent(count, largestActive), ticks,
                messages.get("match.meter.srLabel", count, largestActive),
                messages.get("match.meter.srThresholds", metSegments));
    }

    /// The largest ACTIVE preset met by the vote count (0 when none is) —
    /// the same squad/queue split rule the close capture records.
    private static int largestMet(List<Integer> presets, int count) {
        int met = 0;
        for (Integer preset : presets) {
            if (count >= preset) {
                met = preset;
            }
        }
        return met;
    }

    private List<VoterView> voterViews(List<MatchParticipantInfo> voters,
            Map<UUID, TeamMemberPreviewInfo> previews, int largestMet, ZoneId venueZone, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, venueZone);
        List<VoterView> views = new ArrayList<>(voters.size());
        int position = 0;
        for (MatchParticipantInfo voter : voters) {
            views.add(new VoterView(chip(voter, previews.get(voter.profileId())), voter.votedAt().toString(),
                    votedAtText(voter.votedAt(), venueZone, today),
                    largestMet > 0 && position >= largestMet));
            position++;
        }
        return List.copyOf(views);
    }

    /// Clock time for today's votes, short weekday + time otherwise —
    /// locale-formatted server-side, venue zone.
    private String votedAtText(Instant votedAt, ZoneId venueZone, LocalDate today) {
        boolean sameDay = LocalDate.ofInstant(votedAt, venueZone).equals(today);
        DateTimeFormatter formatter = DateTimeFormatter
                .ofPattern(sameDay ? "HH:mm" : "EEE HH:mm")
                .withLocale(locale());
        return formatter.withZone(venueZone).format(votedAt);
    }

    /// The "closes in …" chip — server-rendered at request time, only while
    /// the close sits within the next 24 h (a JS ticker is NOT required;
    /// the value refreshes on reload).
    private String countdownText(MatchInfo match, boolean kickedOff, boolean cancelled,
            boolean ballotClosed, Instant now) {
        if (kickedOff || cancelled || ballotClosed) {
            return null;
        }
        long minutes = Duration.between(now, match.votingClosesAt()).toMinutes();
        if (minutes <= 0 || minutes > Duration.ofHours(24).toMinutes()) {
            return null;
        }
        long hours = minutes / 60;
        long rest = minutes % 60;
        StringBuilder span = new StringBuilder();
        if (hours > 0) {
            span.append(messages.get("match.close.countdown.h", hours));
        }
        if (rest > 0) {
            if (hours > 0) {
                span.append(' ');
            }
            span.append(messages.get("match.close.countdown.m", rest));
        }
        return messages.get("match.close.countdown", span.toString());
    }

    private String bannerText(String ballotState, boolean kickedOff, boolean cancelled,
            boolean ballotClosed) {
        return !kickedOff && !cancelled && !ballotClosed
                && BALLOT_SOFT_LOCKED.equals(ballotState)
                ? messages.get("match.ballot.locked.banner") : null;
    }

    /// The per-state copy line (the matrix): voter hints while the window is
    /// open, the honest confirmed/closed notes, the immutability lines.
    private String hint(MatchInfo match, boolean kickedOff, boolean confirmed,
            boolean cancelled, boolean played, int smallest, ZoneId venueZone,
            boolean ballotClosed) {
        if (cancelled) {
            return match.cancelledAt() == null ? null
                    : messages.get("match.cancelled.immutable",
                            datedTimeView(match.cancelledAt(), venueZone).display());
        }
        if (played) {
            return messages.get("match.completed.immutable");
        }
        if (kickedOff) {
            return null;
        }
        if (confirmed) {
            return match.myBallot() ? messages.get("match.confirmed.lockedNote") : null;
        }
        if (ballotClosed) {
            return messages.get("match.ballot.closed.note",
                    datedTimeView(match.votingClosesAt(), venueZone).display());
        }
        if (match.myBallot()) {
            if (BALLOT_SOFT_LOCKED.equals(match.ballotState())) {
                return messages.get("match.ballot.locked.note", smallest);
            }
            return messages.get("match.ballot.youHint",
                    datedTimeView(match.votingClosesAt(), venueZone).display());
        }
        return null;
    }

    private String meterRowText(MatchInfo match, boolean kickedOff, boolean cancelled,
            boolean confirmed, boolean ballotClosed, List<Integer> presets, int smallest,
            int largestActive, int largestMet) {
        if (kickedOff || cancelled || ballotClosed) {
            return null;
        }
        int count = match.participantCount();
        if (confirmed) {
            return messages.get("match.count.quorum", count, match.confirmedSize());
        }
        if (largestActive > 0 && count >= largestActive) {
            return messages.get("match.count.full", count);
        }
        if (largestMet > 0) {
            return messages.get("match.count.squad", count, largestMet, count - largestMet);
        }
        return messages.get("match.count.below", count, Math.max(0, smallest - count));
    }

    /// The meter row's right span: the resolved side once confirmed, the
    /// countdown while it is fresh, otherwise the quiet "size resolves at
    /// close" caption.
    private String meterSideText(boolean confirmed, String sideText, String countdown,
            List<Integer> presets) {
        if (confirmed) {
            return sideText;
        }
        return countdown != null ? countdown : messages.get("match.meter.caption",
                presetList(presets, false));
    }

    /// "10 (5 v 5) or 12 (6 v 6)" (with side labels) / "10 or 12" (numbers).
    private String presetList(List<Integer> presets, boolean withSideLabels) {
        String or = messages.get("match.form.sizeOr");
        return presets.stream()
                .map(preset -> withSideLabels
                        ? preset + " (" + presetSideLabel(preset) + ")" : String.valueOf(preset))
                .collect(Collectors.joining(" " + or + " "));
    }

    private String presetSideLabel(int preset) {
        return switch (preset) {
            case 10 -> messages.get("match.side.5v5");
            case 12 -> messages.get("match.side.6v6");
            default -> messages.get("match.size.opt.players", preset);
        };
    }

    private String votersCaption(boolean kickedOff, boolean ballotClosed, int voterCount) {
        if (kickedOff) {
            return messages.get("matches.hero.roster", voterCount);
        }
        return messages.get(ballotClosed ? "match.voters.closedCaption"
                : "match.voters.caption", voterCount);
    }

    /// The waiting-queue strip: voters beyond the largest met preset —
    /// identical to the close capture's squad/queue split.
    private String queueStripText(MatchInfo match, boolean kickedOff, boolean cancelled,
            boolean ballotClosed, int largestMet) {
        if (kickedOff || cancelled || ballotClosed || largestMet <= 0
                || match.participantCount() <= largestMet) {
            return null;
        }
        List<String> waiting = match.voters().stream()
                .skip(largestMet)
                .map(voter -> voter.fullName() == null
                        ? messages.get("matches.roster.unavailable") : voter.fullName())
                .toList();
        if (waiting.isEmpty()) {
            return null;
        }
        return messages.get("match.waitingQueue.label", waiting.size(),
                String.join(", ", waiting)) + " — " + messages.get("match.waitingQueue.note");
    }

    /// The admin fill-in disclosure: only for a CLOSED still-DRAFT match,
    /// and only when the viewer admins the team.
    private FillInView fillInView(MatchWithTeamInfo row, MatchInfo match, boolean kickedOff,
            boolean cancelled, boolean ballotClosed, List<TeamMemberInfo> adminCandidates) {
        if (kickedOff || cancelled || !row.isAdmin() || !ballotClosed
                || !STATUS_DRAFT.equals(match.status())) {
            return null;
        }
        Set<UUID> voted = match.voters().stream()
                .map(MatchParticipantInfo::profileId).collect(Collectors.toSet());
        List<FillInOptionView> options = adminCandidates.stream()
                .filter(member -> !voted.contains(member.profileId()))
                .map(member -> new FillInOptionView(member.profileId(), member.fullName()))
                .toList();
        return new FillInView(options);
    }

    private String statusClass(boolean kickedOff, boolean confirmed, boolean cancelled,
            boolean played, boolean ballotClosed, boolean softLocked) {
        if (kickedOff) {
            return cancelled ? "status-cancelled" : played ? "status-closed" : "status-started";
        }
        if (cancelled) {
            return "status-cancelled";
        }
        if (confirmed) {
            return "status-confirmed";
        }
        if (ballotClosed) {
            return "status-closed";
        }
        return softLocked ? "status-soft" : "status-open";
    }

    private String statusText(boolean kickedOff, boolean confirmed, boolean cancelled,
            boolean played, boolean ballotClosed, boolean softLocked) {
        if (kickedOff) {
            return cancelled ? messages.get("match.status.cancelled")
                    : played ? messages.get("match.status.played")
                    : messages.get("match.status.started");
        }
        if (cancelled) {
            return messages.get("match.status.cancelled");
        }
        if (confirmed) {
            return messages.get("match.status.confirmed");
        }
        if (ballotClosed) {
            return messages.get("match.status.closed");
        }
        return softLocked ? messages.get("match.status.softLocked")
                : messages.get("match.status.open");
    }

    private String countText(MatchInfo match, boolean kickedOff, boolean cancelled,
            boolean confirmed, boolean ballotClosed, int smallest) {
        if (kickedOff || cancelled) {
            return messages.get("match.count.frozen", match.participantCount());
        }
        if (confirmed) {
            return messages.get("match.count.quorum", match.participantCount(),
                    match.confirmedSize());
        }
        if (ballotClosed) {
            return messages.get("match.count.quorum", match.participantCount(), smallest);
        }
        if (BALLOT_SOFT_LOCKED.equals(match.ballotState())) {
            return messages.get("match.count.locked", match.participantCount());
        }
        return messages.get("match.count.quorum", match.participantCount(), smallest);
    }

    private String sideNames(List<ResultParticipantInfo> side) {
        return side.stream().map(ResultParticipantInfo::fullName)
                .collect(Collectors.joining(", "));
    }

    // --- result entry: the two-phase confirmed-then-score flow --------------

    /**
     * Phase L (lineups): the two submit intents — Prefill copies the current
     * proposal's sides into the draft (explicitly NOT an acceptance; the
     * proposal and ballot stay unchanged), Confirm validates the staged
     * lineups all-or-nothing and reveals Phase S from the flash-carried
     * draft. NO durable write happens in this phase.
     */
    @PostMapping("/teams/{teamId}/matches/{matchId}/result/lineup")
    String lineup(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(defaultValue = "confirm") String intent,
            @RequestParam(required = false) String scoreA,
            @RequestParam(required = false) String scoreB,
            @RequestParam(required = false) List<UUID> sideA,
            @RequestParam(required = false) List<UUID> sideB,
            @RequestParam(required = false) String guestsA,
            @RequestParam(required = false) String guestsB,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect) {
        ResultDraft draft = ResultDraft.raw(matchId, scoreA, scoreB,
                stringIds(sideA), stringIds(sideB), rawCount(guestsA), rawCount(guestsB), Map.of());
        if ("prefill".equals(intent)) {
            draft = prefill(teamId, draft, redirect);
        } else {
            draft = confirmLineups(teamId, draft, redirect);
        }
        redirect.addFlashAttribute("resultDraft", draft);
        return redirectBack(teamId, back, team);
    }

    private ResultDraft prefill(UUID teamId, ResultDraft draft, RedirectAttributes redirect) {
        try {
            ProposalInfo proposal = matchSides.proposal(teamId, draft.matchId());
            return ResultDraft.raw(draft.matchId(), draft.scoreA(), draft.scoreB(),
                    stringIds(proposal.sideA()), stringIds(proposal.sideB()), "0", "0", Map.of());
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return draft;
        }
    }

    /// The all-or-nothing confirmation: each side carries at least one named
    /// player or guest, guests stay within the bound, and no player appears
    /// on both sides. A failure re-renders Phase L with the typed draft.
    private ResultDraft confirmLineups(UUID teamId, ResultDraft draft, RedirectAttributes redirect) {
        Map<String, String> fieldErrors;
        try {
            fieldErrors = lineupErrors(draft, guestBound(matchApi.detail(teamId, draft.matchId())));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return draft;
        }
        if (!fieldErrors.isEmpty()) {
            redirect.addFlashAttribute("error", fieldErrors.values().iterator().next());
        }
        return new ResultDraft(draft.matchId(), draft.scoreA(), draft.scoreB(),
                draft.sideA(), draft.sideB(), draft.guestsA(), draft.guestsB(),
                fieldErrors.isEmpty(), fieldErrors);
    }

    private Map<String, String> lineupErrors(ResultDraft draft, int bound) {
        Map<String, String> errors = new LinkedHashMap<>();
        validateDraftSide(errors, "A", draft.sideA(), draft.guestsA(), bound);
        validateDraftSide(errors, "B", draft.sideB(), draft.guestsB(), bound);
        Set<String> seen = new HashSet<>();
        if (Stream.concat(draft.sideA().stream(), draft.sideB().stream()).anyMatch(id -> !seen.add(id))) {
            errors.put(ResultDraft.FIELD_SIDES,
                    messages.get("error.result_participant_duplicated"));
        }
        return errors;
    }

    private void validateDraftSide(Map<String, String> errors, String side, List<String> players,
            String rawGuests, int bound) {
        Integer guests = wholeNumber(rawGuests);
        if (guests == null || guests < 0) {
            errors.put("guests" + side, messages.get("error.result_sides_invalid"));
        } else if (guests > bound) {
            errors.put("guests" + side, messages.get("match.result.guestOverLimit", side, bound));
        } else if (players.isEmpty() && guests == 0) {
            errors.put("empty" + side, messages.get("match.result.emptySide", sideLabel(side)));
        }
    }

    private int guestBound(MatchInfo match) {
        if (match.confirmedSize() != null) {
            return match.confirmedSize();
        }
        List<Integer> presets = matchApi.ballotPresets();
        return presets.isEmpty() ? 0 : presets.getFirst();
    }

    private String sideLabel(String side) {
        return messages.get("A".equals(side) ? "history.sideA" : "history.sideB");
    }

    private static List<String> stringIds(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().map(UUID::toString).toList();
    }

    private static String rawCount(String guests) {
        return guests == null || guests.isBlank() ? "0" : guests;
    }

    private static Integer wholeNumber(String raw) {
        if (raw == null || raw.length() > 64 || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw).intValueExact();
        } catch (NumberFormatException | ArithmeticException invalid) {
            return null;
        }
    }

    /**
     * Phase S + the change-lineups intent: the ONE form's submits — the
     * COMPLETE result (sides + guests + score) posts atomically through the
     * existing recording contract; Change lineups returns to Phase L with
     * the whole draft (typed scores included) carried. Failed writes keep
     * the confirmed draft so the typed values re-render (input-preservation).
     */
    @PostMapping("/teams/{teamId}/matches/{matchId}/result")
    String recordResult(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) String scoreA,
            @RequestParam(required = false) String scoreB,
            @RequestParam(required = false) List<UUID> sideA,
            @RequestParam(required = false) List<UUID> sideB,
            @RequestParam(required = false) String guestsA,
            @RequestParam(required = false) String guestsB,
            @RequestParam(required = false) String intent,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect) {
        if ("changeLineups".equals(intent)) {
            redirect.addFlashAttribute("resultDraft", new ResultDraft(matchId,
                    scoreA, scoreB,
                    stringIds(sideA), stringIds(sideB), rawCount(guestsA), rawCount(guestsB),
                    false, Map.of()));
            return redirectBack(teamId, back, team);
        }
        Integer guestsOnA = wholeNumber(rawCount(guestsA));
        Integer guestsOnB = wholeNumber(rawCount(guestsB));
        boolean guestsParseable = guestsOnA != null && guestsOnB != null
                && guestsOnA >= 0 && guestsOnB >= 0;
        try {
            if (!guestsParseable) {
                throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
            }
            matchApi.recordResult(teamId, matchId, requiredScore(scoreA),
                    requiredScore(scoreB), sideA == null ? List.of() : sideA,
                    sideB == null ? List.of() : sideB,
                    guestsOnA, guestsOnB);
            redirect.addFlashAttribute("message", messages.get("match.result.recorded"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute("resultDraft", new ResultDraft(matchId,
                    scoreA, scoreB,
                    stringIds(sideA), stringIds(sideB), rawCount(guestsA), rawCount(guestsB),
                    guestsParseable, Map.of()));
        }
        return redirectBack(teamId, back, team);
    }

    private static int requiredScore(String raw) {
        Integer score = wholeNumber(raw);
        return score == null ? -1 : score;
    }

    /** The score-only version-guarded edit; a raced conflict keeps the typed
     *  score (the fresh version arrives on the next read). */
    @PostMapping("/teams/{teamId}/matches/{matchId}/result/edit")
    String editResult(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) String scoreA,
            @RequestParam(required = false) String scoreB,
            @RequestParam(required = false) Long version,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect) {
        try {
            matchApi.editResult(teamId, matchId, requiredScore(scoreA), requiredScore(scoreB),
                    version == null ? -1 : version);
            redirect.addFlashAttribute("message", messages.get("match.result.recorded"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute("scoreDraft",
                    new ScoreDraft(matchId, scoreA, scoreB));
        }
        return redirectBack(teamId, back, team);
    }

    /** The two-step admin deletion: opening the danger details IS the
     *  confirmation step; the submit here is the second. */
    @PostMapping("/teams/{teamId}/matches/{matchId}/result/delete")
    String deleteResult(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect) {
        try {
            matchApi.deleteResult(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.result.deleted"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return redirectBack(teamId, back, team);
    }

    // --- proposal panel writes (server round-trip re-render) -----------------

    /** Generate: rendered only when no proposal exists; the honest domain
     *  rejections (window closed, inputs unavailable) surface as flashes. */
    @PostMapping("/teams/{teamId}/matches/{matchId}/proposal")
    Object generateProposal(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) String panelAjax,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect, Model model) {
        try {
            matchSides.propose(teamId, matchId);
            redirect.addFlashAttribute("message", messages.get("match.proposal.flash.generate"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return afterPanelWrite(teamId, matchId, panelAjax, back, team, redirect, model);
    }

    /** Swap in place: revision + the two player selects (the keyboard/no-JS
     *  truth); the raced revision is the honest PROPOSAL_EDIT_CONFLICT. */
    @PostMapping("/teams/{teamId}/matches/{matchId}/proposal/swap")
    Object swapProposal(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) Long revision,
            @RequestParam(required = false) UUID playerA,
            @RequestParam(required = false) UUID playerB,
            @RequestParam(required = false) String panelAjax,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect, Model model) {
        try {
            matchSides.swap(teamId, matchId, revision == null ? -1 : revision, playerA, playerB);
            redirect.addFlashAttribute("message", messages.get("match.proposal.flash.swap"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            redirect.addFlashAttribute(PROPOSAL_SWAP_DRAFT, new ProposalSwapDraft(matchId, playerA, playerB));
            redirect.addFlashAttribute("expandedMatchId", matchId);
        }
        return afterPanelWrite(teamId, matchId, panelAjax, back, team, redirect, model);
    }

    /** Regenerate (new seed): hidden revision + button. */
    @PostMapping("/teams/{teamId}/matches/{matchId}/proposal/regenerate")
    Object regenerateProposal(@PathVariable UUID teamId, @PathVariable UUID matchId,
            @RequestParam(required = false) Long revision,
            @RequestParam(required = false) String panelAjax,
            @RequestParam(required = false) String back,
            @RequestParam(required = false) List<UUID> team,
            RedirectAttributes redirect, Model model) {
        try {
            matchSides.regenerate(teamId, matchId, revision == null ? -1 : revision);
            redirect.addFlashAttribute("message",
                    messages.get("match.proposal.flash.regenerate"));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return afterPanelWrite(teamId, matchId, panelAjax, back, team, redirect, model);
    }

    /**
     * The JS panel-fragment refresh: a successful POST carrying panelAjax=1
     * returns the re-rendered panel fragment in place of the redirect (the
     * page never reloads), with the same server-authored feedback as a redirect.
     */
    private Object afterPanelWrite(UUID teamId, UUID matchId, String panelAjax,
            String back, List<UUID> team, RedirectAttributes redirect, Model model) {
        if ("1".equals(panelAjax)) {
            ProposalPanelView panel = proposalPanelFor(teamId, matchId);
            if (panel != null) {
                model.addAttribute("panel", panel);
                model.addAttribute("panelAjaxError", redirect.getFlashAttributes().get("error"));
                model.addAttribute("panelAjaxMessage", redirect.getFlashAttributes().get("message"));
                model.addAttribute(PROPOSAL_SWAP_DRAFT, redirect.getFlashAttributes().get(PROPOSAL_SWAP_DRAFT));
                model.addAttribute("teamLocked", "team".equals(back));
                model.addAttribute("activeFilter", team == null ? List.of() : team);
                return "fragments/proposal-panel :: panel(panel=${panel})";
            }
        }
        return redirectBack(teamId, back, team);
    }

    /** One row's panel view for the fragment refresh: re-derives the same
     *  state the page render used (one proposal read + the admin flag). */
    private ProposalPanelView proposalPanelFor(UUID teamId, UUID matchId) {
        try {
            var team = teamApi.team(teamId);
            ProposalInfo proposal = null;
            try {
                proposal = matchSides.proposal(teamId, matchId);
            } catch (BusinessException missing) {
                // Missing proposal — the fragment renders the missing state.
            }
            var detail = matchApi.detail(teamId, matchId);
            boolean played = STATUS_COMPLETED.equals(detail.status());
            boolean cancelled = STATUS_CANCELLED.equals(detail.status());
            Instant now = clock.instant();
            boolean kickedOff = !now.isBefore(detail.startsAt());
            if (cancelled || (!kickedOff && !ballotClosedFor(detail, false, now))
                    || (kickedOff && proposal == null)) {
                return null;
            }
            boolean eligible = team.viewerIsAdmin() && proposalsEnabled && !cancelled
                    && !kickedOff && !played && BALLOT_CLOSED.equals(detail.ballotState());
            boolean windowClosed = played;
            return proposalPanels.assemble(teamId, matchId, proposalsEnabled,
                    team.viewerIsAdmin(), eligible, windowClosed, proposal, venueZone());
        } catch (BusinessException gone) {
            return null;
        }
    }

    /** The panel fragment (JS refresh target): the exact fragment the page
     *  embeds, for ONE match. */
    @GetMapping("/teams/{teamId}/matches/{matchId}/proposal-panel")
    String proposalPanelFragment(@PathVariable UUID teamId, @PathVariable UUID matchId,
            Model model, RedirectAttributes redirect) {
        ProposalPanelView panel = proposalPanelFor(teamId, matchId);
        if (panel == null) {
            redirect.addFlashAttribute("error", messages.get("error.match_not_found"));
            return "redirect:/teams/" + teamId + "/matches";
        }
        model.addAttribute("panel", panel);
        return "fragments/proposal-panel :: panel(panel=${panel})";
    }

    private ZoneId venueZone() {
        return venueZone(matchApi.kickOffSlots());
    }

    // --- result-entry view assembly -----------------------------------------

    /**
     * The kicked-off row's result area for admins: the blocked note before
     * the scheduled end, the two-phase entry per the flash-carried draft, or
     * the recorded view. Members render none of it.
     */
    private ResultEntryView resultEntry(MatchWithTeamInfo row, MatchInfo match,
            boolean kickedOff, boolean cancelled, ResultInfo result, ProposalInfo proposal,
            ResultDraft draft, List<TeamMemberInfo> adminCandidates, ZoneId venueZone,
            Instant now, Integer seasonSequence) {
        if (cancelled || !kickedOff || !row.isAdmin()) {
            return null;
        }
        if (result != null) {
            return new ResultEntryView(true, null, null, null,
                    recordedView(result, venueZone, seasonSequence));
        }
        if (STATUS_COMPLETED.equals(match.status())) {
            return null;
        }
        if (now.isBefore(match.matchEndInstant())) {
            return new ResultEntryView(false, messages.get("match.result.notEnded",
                    datedTimeView(match.matchEndInstant(), venueZone).display()),
                    null, null, null);
        }
        boolean hasDraft = draft != null && match.id().equals(draft.matchId());
        boolean confirmed = hasDraft && draft.confirmed();
        if (confirmed) {
            return new ResultEntryView(true, null, null,
                    scoreView(row.teamId(), match, draft, adminCandidates, venueZone), null);
        }
        return new ResultEntryView(true, null,
                boardView(row.teamId(), match, hasDraft ? draft : null, proposal,
                        adminCandidates, venueZone),
                null, null);
    }

    /**
     * Phase L: pool/side chips over the SAME fields the native selects
     * submit (the payload is identical with and without JS). The pool is
     * the frozen roster (the page's snapshot); the select options add the
     * current teammates (the replacement candidates).
     */
    private ResultBoardView boardView(UUID teamId, MatchInfo match, ResultDraft draft,
            ProposalInfo proposal, List<TeamMemberInfo> adminCandidates, ZoneId venueZone) {
        List<ResultChipView> options = new ArrayList<>();
        Map<UUID, String> names = new LinkedHashMap<>();
        for (MatchParticipantInfo participant : rosterOf(match)) {
            names.putIfAbsent(participant.profileId(), participant.fullName());
            options.add(new ResultChipView(participant.profileId(), participant.fullName()));
        }
        for (TeamMemberInfo member : adminCandidates) {
            if (!names.containsKey(member.profileId())) {
                names.put(member.profileId(), member.fullName());
                options.add(new ResultChipView(member.profileId(), member.fullName()));
            }
        }
        Set<UUID> onA = ids(draft != null ? draft.sideA() : List.of());
        Set<UUID> onB = ids(draft != null ? draft.sideB() : List.of());
        List<ResultChipView> pool = options.stream()
                .filter(option -> !onA.contains(option.profileId())
                        && !onB.contains(option.profileId()))
                .toList();
        int bound = guestBound(match);
        return new ResultBoardView(teamId, match.id(), pool,
                chips(onA, names, options), chips(onB, names, options), options,
                draft == null ? List.of() : draft.sideA(),
                draft == null ? List.of() : draft.sideB(),
                draft == null ? null : draft.scoreA(),
                draft == null ? null : draft.scoreB(),
                draft == null || draft.guestsA() == null ? "0" : draft.guestsA(),
                draft == null || draft.guestsB() == null ? "0" : draft.guestsB(),
                bound,
                proposal != null,
                messages.get("match.result.assign.hint"),
                messages.get("match.result.arrowHint"),
                messages.get("match.result.guestLimit", bound),
                messages.get("match.result.prefill.note"),
                draft == null ? Map.of() : draft.fieldErrors());
    }

    /// Phase S: the confirmed lineups as read-only chips + the carried
    /// guests + the typed scores (empty until typed).
    private ResultScoreView scoreView(UUID teamId, MatchInfo match, ResultDraft draft,
            List<TeamMemberInfo> adminCandidates, ZoneId venueZone) {
        Map<UUID, String> names = new LinkedHashMap<>();
        for (MatchParticipantInfo participant : rosterOf(match)) {
            names.putIfAbsent(participant.profileId(), participant.fullName());
        }
        for (TeamMemberInfo member : adminCandidates) {
            names.putIfAbsent(member.profileId(), member.fullName());
        }
        Set<UUID> onA = ids(draft.sideA());
        Set<UUID> onB = ids(draft.sideB());
        int guestsA = count(draft.guestsA());
        int guestsB = count(draft.guestsB());
        return new ResultScoreView(teamId, match.id(),
                chips(onA, names, List.of()), chips(onB, names, List.of()),
                guestsA, guestsB,
                messages.get("match.result.headcounts",
                        (long) onA.size() + guestsA, (long) onB.size() + guestsB),
                draft.scoreA(), draft.scoreB(), draft.fieldErrors());
    }

    private ResultRecordedView recordedView(ResultInfo result, ZoneId venueZone,
            Integer seasonSequence) {
        String suffixA = messages.get("match.result.guestsSuffix", result.guestsA());
        String suffixB = messages.get("match.result.guestsSuffix", result.guestsB());
        return new ResultRecordedView(result.scoreA(), result.scoreB(),
                joined(result.sideA()) + spaced(suffixA), joined(result.sideB()) + spaced(suffixB),
                messages.get("match.result.recordedMeta",
                        seasonSequence == null ? "—" : seasonSequence, result.version()),
                result.version());
    }

    private String joined(List<ResultParticipantInfo> side) {
        return side.stream().map(ResultParticipantInfo::fullName)
                .collect(Collectors.joining(", "));
    }

    /// The guests suffix rides the squads line with a space when present.
    private static String spaced(String suffix) {
        return suffix == null || suffix.isBlank() ? "" : " " + suffix;
    }

    private List<ResultChipView> chips(Set<UUID> ids, Map<UUID, String> names,
            List<ResultChipView> order) {
        Map<UUID, ResultChipView> byId = order.stream()
                .collect(Collectors.toMap(ResultChipView::profileId, Function.identity(),
                        (first, second) -> first, LinkedHashMap::new));
        return ids.stream().map(id -> {
            ResultChipView known = byId.get(id);
            if (known != null) {
                return known;
            }
            String name = names.get(id);
            return new ResultChipView(id, name == null
                    ? messages.get("matches.roster.unavailable") : name);
        }).toList();
    }

    private static Set<UUID> ids(List<String> raw) {
        Set<UUID> ids = new HashSet<>();
        if (raw == null) {
            return ids;
        }
        for (String id : raw) {
            try {
                ids.add(UUID.fromString(id));
            } catch (IllegalArgumentException malformed) {
                // An unparsable posted id is the server's honest rejection
                // downstream; it never silently joins a side.
            }
        }
        return ids;
    }

    private static int count(String raw) {
        Integer value = wholeNumber(raw);
        return value == null ? 0 : Math.max(0, value);
    }

    /** The kicked-off roster: the page's snapshot participants (the close
     *  capture's fallback — the same set the REST recording accepts). */
    private static List<MatchParticipantInfo> rosterOf(MatchInfo match) {
        return match.participants() == null ? List.of() : match.participants();
    }

    /** "1 h" / "1.5 h" / "2 h" … — the whole/half-hour preset formatting. */
    private String durationLabel(int minutes) {
        if (minutes % 60 == 0) {
            return messages.get("match.duration.hours", minutes / 60);
        }
        return messages.get("match.duration.halfHours", minutes / 60.0);
    }

    /// The display side structure of the RESOLVED preset (null while open).
    private String sideText(Integer confirmedSize) {
        if (confirmedSize == null) {
            return null;
        }
        return switch (confirmedSize) {
            case 10 -> messages.get("match.side.5v5");
            case 12 -> messages.get("match.side.6v6");
            default -> messages.get("match.side.tournament");
        };
    }

    /// Votes while the window is open: a DRAFT match whose ballot accepts
    /// votes (OPEN/SOFT_LOCKED) and whose close instant has not passed.
    private static boolean windowOpen(String status, String ballotState, boolean kickedOff,
            boolean pastClose) {
        return !kickedOff && !pastClose && STATUS_DRAFT.equals(status)
                && (BALLOT_OPEN.equals(ballotState) || BALLOT_SOFT_LOCKED.equals(ballotState));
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

    private static int meterPercent(int participantCount, int scaleMax) {
        if (scaleMax <= 0) {
            return 0;
        }
        return Math.min(100, participantCount * 100 / scaleMax);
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
