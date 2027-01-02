package com.decoupledx.teammanagement.webui

import spock.lang.Specification
import java.util.PropertyResourceBundle

/**
 * BV-143: every NEW copy key of the FEAT-004 surfaces resolves in ALL FOUR
 * bundles (base default = English, _en, _pl, _el) — the panel keys, the
 * result-entry keys, the history chip label and the leaderboard page keys.
 */
class WebUiI18nCompletenessSpec extends Specification {

    private static final List<String> NEW_KEYS = [
            // --- proposal panel ---
            "match.proposal.title", "match.proposal.auto", "match.proposal.adjusted",
            "match.proposal.generated", "match.proposal.seedLine", "match.proposal.seedLine.legacy",
            "match.proposal.totalPower", "match.proposal.players", "match.proposal.bench",
            "match.proposal.missing.admin", "match.proposal.missing.member",
            "match.proposal.disabled.note", "match.proposal.windowClosed", "match.proposal.legacy",
            "match.proposal.generate", "match.proposal.generate.hint",
            "match.proposal.swap", "match.proposal.swap.with", "match.proposal.swap.hint",
            "match.proposal.swap.chips",
            "match.proposal.regenerate", "match.proposal.regenerate.hint",
            "match.proposal.flash.generate", "match.proposal.flash.swap", "match.proposal.flash.regenerate",
            "match.proposal.balance", "match.proposal.balance.powerImbalance",
            "match.proposal.balance.pairingPenalty", "match.proposal.balance.positionImbalance",
            "match.proposal.balance.sideRotation", "match.proposal.balance.penaltyTotal",
            "match.proposal.balance.balanceScore", "match.proposal.balance.winProbabilities",
            "match.proposal.balance.note",
            // --- history chip ---
            "history.powerTotal",
            // --- leaderboard page ---
            "leaderboard.power", "leaderboard.record", "leaderboard.seasonLabel",
            "leaderboard.seasonLive", "leaderboard.archivedPill", "leaderboard.go",
            "leaderboard.subtitle", "leaderboard.archivedNote",
            "season.end.adminTitle",
            // --- result entry ---
            "match.result.step.lineup", "match.result.step.score", "match.result.pool",
            "match.result.poolLeft", "match.result.assign.hint", "match.result.arrowHint",
            "match.result.replace", "match.result.replaceWith", "match.result.replace.teammate",
            "match.result.replace.guest", "match.result.guestsOn", "match.result.guestLimit",
            "match.result.guestLabel.placeholder", "match.result.prefill", "match.result.prefill.note",
            "match.result.confirm", "match.result.lineupConfirmed", "match.result.changeLineups",
            "match.result.headcounts", "match.result.notEnded", "match.result.emptySide",
            "match.result.guestOverLimit", "match.result.deleted", "match.result.guestsSuffix",
            "match.result.recordedMeta", "match.result.nojs.title", "match.result.confirmFirst",
            "match.result.guest", "match.result.named", "match.result.guestsCount",
            "match.result.correctScore", "match.result.correctHint", "match.result.delete",
            "match.result.deleteWarning", "match.result.deleteNoReopen",
            // --- surfaced conflict flashes ---
            "error.match_not_ended", "error.proposal_not_found", "error.proposals_disabled",
            "error.proposal_window_closed", "error.proposal_edit_conflict",
            "error.proposal_swap_invalid", "error.proposal_inputs_unavailable",
            "error.proposal_already_finalized", "error.proposal_finalization_retired"
    ]

    private static Map<String, String> bundle(String name) {
        def stream = new InputStreamReader(
                WebUiI18nCompletenessSpec.class
                        .getResourceAsStream("/messages/messages" + name + ".properties"),
                java.nio.charset.StandardCharsets.UTF_8)
        def bundle = new PropertyResourceBundle(stream)
        (bundle.keySet() as List).sort().collectEntries { [(it): bundle.getString(it)] }
    }

    def "every new FEAT-004 key resolves in all four bundles (BV-143)"() {
        given:
        def bundles = [
                base: bundle(""),
                en: bundle("_en"),
                pl: bundle("_pl"),
                el: bundle("_el")
        ]
        expect: "each key is present in each bundle with a non-blank value"
        bundles.each { language, keys ->
            NEW_KEYS.each { key ->
                assert keys.containsKey(key) && !keys[key].isBlank():
                        "missing " + key + " in bundle " + language
            }
        }
        and: "the reused leaderboard/team keys stay present too"
        bundles.each { language, keys ->
            ["leaderboard.heading", "leaderboard.season", "leaderboard.empty", "leaderboard.rank",
             "leaderboard.player", "leaderboard.tier", "leaderboard.points", "leaderboard.winRate",
             "leaderboard.games", "leaderboard.full", "team.leaderboard.link", "member.backToTeam",
             "season.end.button", "season.end.hint", "season.end.flash",
             "match.result.legend", "match.result.scoreA", "match.result.scoreB",
             "match.result.sideA", "match.result.sideB", "match.result.save", "match.result.recorded"].each { key ->
                assert keys.containsKey(key): "missing reused key " + key + " in " + language
            }
        }
    }
}
