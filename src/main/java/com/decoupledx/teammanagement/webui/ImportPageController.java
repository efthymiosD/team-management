package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.ranking.adapter.api.MatchBatchGameRequest;
import com.decoupledx.teammanagement.ranking.adapter.api.MatchBatchImportInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.MatchBatchImportRequest;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.shared.PayloadConflictException;
import com.decoupledx.teammanagement.team.adapter.api.ImportedMemberInfo;
import com.decoupledx.teammanagement.team.adapter.api.ImportedPlayer;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberImportInfo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import tools.jackson.databind.ObjectMapper;

/**
 * The admin import pages (FEAT-003, plan v2 amendment): the players form
 * (required canonical phone per row, the D9 phone-conflict warning flow)
 * and the matches form (the D12 kick-off-conflict REPLACE/SKIP flow), plus
 * the per-team lock's friendly busy feedback. ONE form per page and per
 * visible state — failures re-render with the flash-carried draft (file
 * input the inherent exception); every business judgment stays server-side.
 */
@Controller
@RequiredArgsConstructor
class ImportPageController {

    private final TeamApi teamApi;
    private final RankingApi rankingApi;
    private final SeasonApi seasonApi;
    private final WebMessages messages;
    private final ObjectMapper json;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @Value("${app.import.max-players:100}")
    private int maxPlayers;

    @Value("${app.import.max-games:200}")
    private int maxGames;

    // --- players ------------------------------------------------------------

    @GetMapping("/teams/{teamId}/members/import")
    String playersPage(@PathVariable UUID teamId, Model model, RedirectAttributes redirect) {
        String blocked = adminGate(teamId, redirect);
        if (blocked != null) {
            return blocked;
        }
        model.addAttribute("teamId", teamId);
        model.addAttribute("maxPlayers", maxPlayers);
        return "members-import";
    }

    @PostMapping("/teams/{teamId}/members/import")
    String importPlayers(@PathVariable UUID teamId,
            @RequestParam(required = false) String payload,
            @RequestParam(required = false) MultipartFile payloadFile,
            @RequestParam(defaultValue = "false") boolean confirmPhoneConflicts,
            RedirectAttributes redirect) {
        String blocked = adminGate(teamId, redirect);
        if (blocked != null) {
            return blocked;
        }
        String draft = draftOf(payload, payloadFile);
        try {
            TeamMemberImportInfo info = teamApi.importMembers(teamId, parsePlayers(draft),
                    confirmPhoneConflicts);
            redirect.addFlashAttribute("importOutcome", new PlayersImportOutcome(
                    info.importedCount(), info.skippedCount(), rows(teamId, info.imported())));
        } catch (PayloadConflictException conflict) {
            redirect.addFlashAttribute("phoneConflicts", phoneConflicts(conflict));
            redirect.addFlashAttribute("payloadDraft", draft);
        } catch (BusinessException failure) {
            redirect.addFlashAttribute("error", messages.errorMessage(failure));
            redirect.addFlashAttribute("errorDetail", failure.getMessage());
            redirect.addFlashAttribute("payloadDraft", draft);
        } catch (IllegalArgumentException malformed) {
            redirect.addFlashAttribute("error", messages.get("import.form.invalidJson"));
            redirect.addFlashAttribute("payloadDraft", draft);
        }
        return "redirect:/teams/" + teamId + "/members/import";
    }

    private List<ImportedPlayerView> rows(UUID teamId, List<ImportedMemberInfo> imported) {
        return imported.stream()
                .filter(member -> member.claimCode() != null)
                .map(member -> new ImportedPlayerView(member.fullName(), member.profileId(),
                        baseUrl + "/teams/" + teamId + "/members/" + member.profileId()
                                + "/claim/" + member.claimCode()))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private List<PhoneConflictView> phoneConflicts(PayloadConflictException conflict) {
        Object payload = conflict.payload().get("phoneConflicts");
        List<PhoneConflictView> views = new ArrayList<>();
        if (payload instanceof List<?> entries) {
            for (Object entry : entries) {
                Map<String, Object> row = (Map<String, Object>) entry;
                views.add(new PhoneConflictView((String) row.get("phone"),
                        (String) row.get("teamName"),
                        Boolean.TRUE.equals(row.get("claimed"))));
            }
        }
        return views;
    }

    // --- matches ------------------------------------------------------------

    @GetMapping("/teams/{teamId}/matches/import")
    String matchesPage(@PathVariable UUID teamId, Model model, RedirectAttributes redirect) {
        String blocked = adminGate(teamId, redirect);
        if (blocked != null) {
            return blocked;
        }
        model.addAttribute("teamId", teamId);
        model.addAttribute("maxGames", maxGames);
        return "matches-import";
    }

    @PostMapping("/teams/{teamId}/matches/import")
    String importMatches(@PathVariable UUID teamId,
            @RequestParam(required = false) String payload,
            @RequestParam(required = false) MultipartFile payloadFile,
            @RequestParam(required = false) String batchId,
            @RequestParam(required = false) String kickOffAction,
            RedirectAttributes redirect) {
        String blocked = adminGate(teamId, redirect);
        if (blocked != null) {
            return blocked;
        }
        String draft = draftOf(payload, payloadFile);
        try {
            MatchBatchImportInfo info = rankingApi.importHistoricalMatches(teamId,
                    new MatchBatchImportRequest(batchId, kickOffAction, parseGames(draft)));
            redirect.addFlashAttribute("matchOutcome", new MatchImportOutcome(
                    info.importedResults(), info.replacedResults(), info.historicalPlayers(),
                    seasonText(teamId, info.seasonId())));
        } catch (PayloadConflictException conflict) {
            redirect.addFlashAttribute("kickoffConflicts", kickoffConflicts(conflict));
            redirect.addFlashAttribute("payloadDraft", draft);
            redirect.addFlashAttribute("batchIdDraft", batchId);
        } catch (BusinessException failure) {
            redirect.addFlashAttribute("error", messages.errorMessage(failure));
            redirect.addFlashAttribute("errorDetail", failure.getMessage());
            redirect.addFlashAttribute("payloadDraft", draft);
            redirect.addFlashAttribute("batchIdDraft", batchId);
        } catch (IllegalArgumentException malformed) {
            redirect.addFlashAttribute("error", messages.get("import.form.invalidJson"));
            redirect.addFlashAttribute("payloadDraft", draft);
            redirect.addFlashAttribute("batchIdDraft", batchId);
        }
        return "redirect:/teams/" + teamId + "/matches/import";
    }

    private String seasonText(UUID teamId, UUID seasonId) {
        if (seasonId == null) {
            return null;
        }
        return seasonApi.seasons(teamId).stream()
                .filter(season -> seasonId.equals(season.seasonId()))
                .findFirst()
                .map(season -> messages.get("history.season", season.sequence()))
                .orElse(null);
    }

    @SuppressWarnings("unchecked")
    private List<KickoffConflictView> kickoffConflicts(PayloadConflictException conflict) {
        Object payload = conflict.payload().get("kickOffConflicts");
        List<KickoffConflictView> views = new ArrayList<>();
        if (payload instanceof List<?> entries) {
            for (Object entry : entries) {
                Map<String, Object> row = (Map<String, Object>) entry;
                views.add(new KickoffConflictView((String) row.get("kickOff"),
                        (String) row.get("label"),
                        row.get("scoreA") + " : " + row.get("scoreB")));
            }
        }
        return views;
    }

    // --- payload plumbing ---------------------------------------------------

    /// A non-empty attached file wins over the pasted text (documented in
    /// the hint); the resulting DRAFT is always the raw JSON text.
    private static String draftOf(String payload, MultipartFile payloadFile) {
        if (payloadFile != null && !payloadFile.isEmpty()) {
            try {
                return new String(payloadFile.getInputStream().readAllBytes(),
                        StandardCharsets.UTF_8);
            } catch (IOException unreadable) {
                return "";
            }
        }
        return payload == null ? "" : payload;
    }

    /// The payload arrives in BOTH shapes — the canonical REST body
    /// ({"players":[…]} / {"games":[…]}, what the generated import files
    /// carry) AND the bare array — normalized to the row list BEFORE any
    /// validation; anything else is the friendly validation error.
    private List<Map<String, Object>> rows(String draft, String wrappedKey) {
        if (draft == null || draft.isBlank()) {
            throw new IllegalArgumentException("empty payload");
        }
        try {
            Object parsed = json.readValue(draft, Object.class);
            if (parsed instanceof Map<?, ?> wrapped && wrapped.get(wrappedKey) instanceof List<?> inner) {
                return castRows(inner);
            }
            if (parsed instanceof List<?> bare) {
                return castRows(bare);
            }
            throw new IllegalArgumentException("unexpected payload shape");
        } catch (tools.jackson.core.JacksonException malformed) {
            throw new IllegalArgumentException("malformed JSON");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castRows(List<?> rows) {
        return rows.stream().map(row -> (Map<String, Object>) row).toList();
    }

    private List<ImportedPlayer> parsePlayers(String draft) {
        List<Map<String, Object>> rows = rows(draft, "players");
        List<ImportedPlayer> players = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            players.add(new ImportedPlayer(text(row.get("fullName")), text(row.get("phone")),
                    date(row.get("birthDate")), text(row.get("nationality")),
                    positions(row.get("preferredPositions"))));
        }
        return players;
    }

    private List<MatchBatchGameRequest> parseGames(String draft) {
        List<Map<String, Object>> rows = rows(draft, "games");
        List<MatchBatchGameRequest> games = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            games.add(new MatchBatchGameRequest(text(row.get("label")), text(row.get("kickOff")),
                    bool(row.get("tournament")), intOf(row.get("scoreA")),
                    intOf(row.get("scoreB")), intOf(row.get("guestsA")),
                    intOf(row.get("guestsB")), names(row.get("sideA")), names(row.get("sideB"))));
        }
        return games;
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static LocalDate date(Object value) {
        try {
            return value == null ? null : LocalDate.parse(String.valueOf(value));
        } catch (DateTimeParseException malformed) {
            throw new IllegalArgumentException("birthDate");
        }
    }

    private static boolean bool(Object value) {
        return Boolean.TRUE.equals(value) || "true".equals(value);
    }

    private static int intOf(Object value) {
        return value == null ? 0 : (int) ((Number) value).longValue();
    }

    @SuppressWarnings("unchecked")
    private static List<String> names(Object value) {
        if (value == null) {
            return List.of();
        }
        return ((List<Object>) value).stream().map(String::valueOf).toList();
    }

    @SuppressWarnings("unchecked")
    private static List<PreferredPosition> positions(Object value) {
        if (value == null) {
            return List.of();
        }
        List<PreferredPosition> roles = new ArrayList<>();
        for (Object raw : (List<Object>) value) {
            roles.add(PreferredPosition.from(String.valueOf(raw)));
        }
        return roles;
    }

    /// Admin-only pages: a non-admin (or outsider) never sees the form —
    /// the flash explains, the redirect lands on the team page (or home).
    private String adminGate(UUID teamId, RedirectAttributes redirect) {
        try {
            var team = teamApi.team(teamId);
            if (team.viewerIsAdmin()) {
                return null;
            }
            redirect.addFlashAttribute("error",
                    messages.errorMessage(new BusinessException(ErrorCode.NOT_TEAM_ADMIN)));
            return "redirect:/teams/" + teamId;
        } catch (BusinessException outsider) {
            redirect.addFlashAttribute("error", messages.errorMessage(outsider));
            return "redirect:/";
        }
    }
}
