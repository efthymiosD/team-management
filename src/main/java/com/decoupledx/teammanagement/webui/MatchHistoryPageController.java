package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.teammanagement.match.adapter.api.MatchApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchHistoryApi;
import com.decoupledx.teammanagement.match.adapter.api.MatchHistoryInfo;
import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/// The member-facing match history page (BV-116): a PRESENTATION-ONLY
/// adapter over the existing member-gated `MatchHistoryApi` read — no
/// domain or API change. Squads render as PLAIN-TEXT snapshot names (the
/// profileId is data, never an attribute or URL); the entry points live on
/// the team page and the team-scoped matches header.
@Controller
@RequiredArgsConstructor
class MatchHistoryPageController {

    private final MatchHistoryApi historyApi;
    private final MatchApi matchApi;
    private final TeamApi teamApi;
    private final WebMessages messages;

    @GetMapping("/teams/{teamId}/history")
    String history(@PathVariable UUID teamId, Model model, RedirectAttributes redirect) {
        try {
            List<MatchHistoryInfo> records = historyApi.history(teamId);
            // The read above is member-gated inside the domain; the identity
            // hero is the un-gated preview (name + logo only).
            var team = teamApi.joinPreview(teamId);
            ZoneId venueZone = ZoneId.of(matchApi.kickOffSlots().zoneId());
            model.addAttribute("teamId", teamId);
            model.addAttribute("teamName", team.name());
            model.addAttribute("teamLogoPath", team.logoPath());
            model.addAttribute("records",
                    records.stream().map(record -> view(record, venueZone)).toList());
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return "redirect:/teams/" + teamId;
        }
        return "history";
    }

    private HistoryRecordView view(MatchHistoryInfo record, ZoneId venueZone) {
        boolean hasLabel = record.label() != null && !record.label().isBlank();
        return new HistoryRecordView(
                record.matchId(),
                record.imported(),
                hasLabel ? record.label() : messages.get("match.label.default"),
                dateBox(record.startsAt(), venueZone, "d"),
                dateBox(record.startsAt(), venueZone, "MMM"),
                record.startsAt().toString(),
                datedTime(record.startsAt(), venueZone),
                offsetLabel(record.startsAt(), venueZone),
                messages.get("history.season", record.seasonSequence()),
                record.scoreA(),
                record.scoreB(),
                names(record.sideA()),
                names(record.sideB()),
                guestsText(record.guestsA()),
                guestsText(record.guestsB()),
                record.powerA(),
                record.powerB());
    }

    /// Zero guests render NO indicator (no "+0 guests" noise).
    private String guestsText(long guests) {
        return guests <= 0 ? null : messages.get("history.guests", guests);
    }

    private static List<String> names(List<ResultParticipantInfo> side) {
        return side.stream().map(ResultParticipantInfo::fullName).collect(Collectors.toList());
    }

    /// The kick-off line: locale-formatted in the venue zone (the truthful
    /// instant rides the <time datetime> attribute; app.js may rewrite the
    /// text browser-locally).
    private String datedTime(Instant instant, ZoneId venueZone) {
        String date = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
                .withLocale(locale()).withZone(venueZone).format(instant);
        String time = DateTimeFormatter.ofPattern("HH:mm")
                .withLocale(locale()).withZone(venueZone).format(instant);
        return date + ", " + time;
    }

    private static String offsetLabel(Instant instant, ZoneId venueZone) {
        return DateTimeFormatter.ofPattern("O", Locale.ENGLISH)
                .withZone(venueZone)
                .format(instant)
                .replace("GMT", "UTC");
    }

    private static String dateBox(Instant instant, ZoneId venueZone, String pattern) {
        return DateTimeFormatter.ofPattern(pattern)
                .withLocale(LocaleContextHolder.getLocale())
                .withZone(venueZone)
                .format(instant);
    }

    private static Locale locale() {
        return LocaleContextHolder.getLocale();
    }
}
