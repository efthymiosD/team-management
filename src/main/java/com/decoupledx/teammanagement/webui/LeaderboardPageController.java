package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.teammanagement.ranking.adapter.api.LeaderboardInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.LeaderboardRowInfo;
import com.decoupledx.teammanagement.ranking.adapter.api.RankingApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi;
import com.decoupledx.teammanagement.season.adapter.api.SeasonInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * The member-gated leaderboard page (BV-133/134): identity hero, season
 * selector (live + archived; the Go button is the no-JS path) and the
 * standings with the POWER column over the existing {@code RankingApi}
 * read. The admin season-end control lives here (relocated from the team
 * page, OQ-4) with its POST route unchanged; the flash restates the outcome.
 */
@Controller
@RequiredArgsConstructor
class LeaderboardPageController {

    private final RankingApi ranking;
    private final TeamApi teamApi;
    private final SeasonApi seasons;
    private final WebMessages messages;

    @GetMapping("/teams/{teamId}/leaderboard")
    String leaderboard(@PathVariable UUID teamId, @RequestParam(required = false) UUID season,
            Model model, RedirectAttributes redirect) {
        try {
            LeaderboardInfo board = ranking.leaderboard(teamId, season);
            var team = teamApi.team(teamId);
            List<SeasonInfo> allSeasons = seasons.seasons(teamId);
            model.addAttribute("teamId", teamId);
            model.addAttribute("teamName", team.name());
            model.addAttribute("teamLogoPath", team.logoPath());
            model.addAttribute("isAdmin", team.viewerIsAdmin());
            model.addAttribute("archived", board.archived());
            model.addAttribute("rows", rows(board.fullList()));
            model.addAttribute("empty", empty(board.fullList()));
            model.addAttribute("seasonOptions", seasonOptions(allSeasons,
                    selectedSeason(board, season, allSeasons)));
            model.addAttribute("openSeasonSequence", openSequence(allSeasons));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return "redirect:/teams/" + teamId;
        }
        return "leaderboard";
    }

    /** The admin season-end (route unchanged from the team-page placement):
     *  single submit + flash restating the outcome (owner-resolved). */
    @PostMapping("/teams/{teamId}/seasons/end")
    String endSeason(@PathVariable UUID teamId, RedirectAttributes redirect) {
        try {
            var ended = seasons.endSeason(teamId);
            redirect.addFlashAttribute("message", messages.get("season.end.flash",
                    ended.archivedSequence(), ended.newSequence()));
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        }
        return "redirect:/teams/" + teamId + "/leaderboard";
    }

    private List<LeaderboardRowView> rows(List<LeaderboardRowInfo> fullList) {
        return fullList.stream().map(row -> new LeaderboardRowView(
                row.rank() == null ? "—" : String.valueOf(row.rank()),
                row.fullName(),
                row.careerTier() == null ? "—" : row.careerTier(),
                row.games(),
                row.wins() + "-" + row.draws() + "-" + row.losses(),
                row.points(),
                row.games() == 0 ? "—" : plain(row.winPercentage()),
                row.power())).toList();
    }

    /// Empty state: no rows, or every row still at zero games (BV-133).
    private static boolean empty(List<LeaderboardRowInfo> fullList) {
        return fullList.isEmpty() || fullList.stream().allMatch(row -> row.games() == 0);
    }

    private static String plain(java.math.BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    /// The live season FIRST, then the archived ones newest-first.
    private List<LeaderboardSeasonOptionView> seasonOptions(List<SeasonInfo> allSeasons,
            UUID selected) {
        List<SeasonInfo> archived = new ArrayList<>(allSeasons);
        SeasonInfo live = archived.isEmpty() ? null : archived.removeLast();
        List<LeaderboardSeasonOptionView> options = new ArrayList<>();
        if (live != null) {
            options.add(new LeaderboardSeasonOptionView(live.seasonId(),
                    messages.get("leaderboard.seasonLive", live.sequence()),
                    live.seasonId().equals(selected)));
        }
        for (int index = archived.size() - 1; index >= 0; index--) {
            SeasonInfo season = archived.get(index);
            options.add(new LeaderboardSeasonOptionView(season.seasonId(),
                    messages.get("leaderboard.season", season.sequence()),
                    season.seasonId().equals(selected)));
        }
        return options;
    }

    private static UUID selectedSeason(LeaderboardInfo board, UUID requested,
            List<SeasonInfo> allSeasons) {
        if (requested != null) {
            return requested;
        }
        return allSeasons.isEmpty() ? board.seasonId() : allSeasons.getLast().seasonId();
    }

    private static Integer openSequence(List<SeasonInfo> allSeasons) {
        return allSeasons.isEmpty() ? null : allSeasons.getLast().sequence();
    }
}
