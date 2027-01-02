package com.decoupledx.teammanagement.webui

import spock.lang.Specification

/**
 * BV-142 cross-cutting scan (markup + JS): every power number is
 * server-rendered — app.js NEVER computes or re-sums power, and the retired
 * proposal-finalize route renders NOWHERE (no template or script carries it,
 * no route is linked). The static assets and templates are read from the
 * build's classpath.
 */
class WebUiPowerDisplayScanSpec extends Specification {

    private static String asset(String path) {
        def stream = Thread.currentThread().contextClassLoader
                .getResourceAsStream(path.startsWith("/") ? path.substring(1) : path)
        stream != null ? stream.text : null
    }

    def "app.js never touches power or the retired finalize route"() {
        given:
        def script = asset("/static/js/app.js")
        expect: "the file exists on the classpath"
        script != null
        and: "no power reference at all — no summing, no re-computation (BV-142)"
        !(script =~ /(?i)power/)
        and: "no finalize reference (BV-137)"
        !(script =~ /(?i)finalize/)
    }

    def "no template renders the retired finalize route"() {
        expect:
        ["/templates/matches.html", "/templates/history.html",
         "/templates/leaderboard.html", "/templates/team.html",
         "/templates/fragments/proposal-panel.html"].every { path ->
            def template = asset(path)
            template != null && !(template =~ /(?i)finalize/)
        }
    }
}
