package com.decoupledx.teammanagement.match

import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean

import static org.mockito.ArgumentMatchers.any
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * FEAT-004 ST-02: the history read exposes per-side CURRENT power totals
 * (BV-125/126/127) resolved through ONE alias-then-batch display read per
 * page (BV-129). Expected values are cross-checked against the playerprofile
 * display read itself — the spec never fabricates ratings.
 */
class MatchHistoryPowerIntegrationSpec extends MatchHistoryFixtures {

    @MockitoSpyBean
    PlayerProfileApi profileApi

    def "test_BV-125 a member reads per-side total power: the guests contribute nothing, sides carry the sums"() {        given: "a recorded 5v5 with one guest on Side A, ratings settled after the replay"
        def teamId = teamIdOf("admin-1", "FC Power")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1", 3, 1, 1, 0)
        settleRatings(10)
        def voters = (1..10).collect { myProfileIdOf("member-" + it, teamId) }

        when: "a plain member reads the history"
        def body = json.readTree(historyBody(teamId, "member-4"))

        then: "the per-side totals equal the participants' current powers, guest slots excluded"
        body[0].get("powerA").intValue() == sidePowerSum(voters.take(5))
        body[0].get("powerB").intValue() == sidePowerSum(voters.drop(5))
        and: "the participant payload pins are intact (power adds NO ids or links)"
        body[0].get("sideA")[0].size() == 2
        body[0].get("sideB")[0].size() == 2
        and: "the totals equal the per-player powers the API serves for the sides"
        def sideA = body[0].get("sideA").collect { it.get("profileId").textValue() }
        sidePowerSum(sideA) == body[0].get("powerA").intValue()
    }

    def "test_BV-126 an imported row carries per-side power from the replay-derived ratings"() {
        given: "an imported game between two historical profiles, ratings settled"
        def teamId = teamIdOf("admin-1", "FC Import Power")
        importMembers("admin-1", teamId, ["Import Nick", "Import Aris"])
        importMatch("admin-1", teamId, [games: [
                [label: "Matchday 1", kickOff: "2026-02-20T18:00:00+01:00", scoreA: 2, scoreB: 0,
                 sideA: ["Import Nick"], sideB: ["Import Aris"], guestsA: 0, guestsB: 0]]])
        settleRatings(2)
        def nick = profileIdByName("Import Nick")
        def aris = profileIdByName("Import Aris")

        when: "a member reads the history"
        def body = json.readTree(historyBody(teamId, "admin-1"))
        def importedRow = body.find { it.get("imported").booleanValue() }

        then: "the imported row's totals ride the replay-derived display power"
        importedRow.get("powerA").intValue() == sidePowerSum([nick])
        importedRow.get("powerB").intValue() == sidePowerSum([aris])
        importedRow.get("matchId").isNull()
    }

    def "test_BV-127 a retired profile id in a recorded side resolves through the rating alias"() {
        given: "an imported game featuring a PENDING placeholder profile, rated by the replay"
        def teamId = teamIdOf("admin-1", "FC Alias")
        (1..3).each { addMember("admin-1", "member-" + it, teamId) }
        def claimer = joinClaimer(teamId)
        def pending = importPending("admin-1", teamId, ["Alias Nick", "Alias Aris"])
        importMatch("admin-1", teamId, [games: [
                [label: "Alias Matchday", kickOff: "2026-02-20T18:00:00+01:00", scoreA: 2, scoreB: 0,
                 sideA: ["Alias Nick"], sideB: ["Alias Aris"], guestsA: 0, guestsB: 0]]])
        settleRatings(2)

        when: "the claimer (already holding a profile) claims the placeholder — a MERGE"
        mvc.perform(post("/api/claims")
                .with(JwtSupport.account(claimer))
                .contentType("application/json")
                .content('{"claimToken":"' + pending["Alias Nick"].claimCode + '"}'))
                .andExpect(status().isOk())
        and: "the identity revision settles: the canonical profile absorbs the placeholder's game"
        def canonical = profileIdForClaimer(claimer, teamId)
        assert awaitReaction(10_000) {
            jdbc.queryForObject("""
                    SELECT count(*) FROM player_ratings r
                    WHERE r.profile_id = ?::uuid AND r.projection = 'SERVED'""",
                    Integer, UUID.fromString(canonical)) == 1
        }

        then: "the history row still snapshots the DEAD placeholder id, but the total comes from the canonical profile"
        def body = json.readTree(historyBody(teamId, "member-1"))
        def importedRow = body.find { it.get("imported").booleanValue() }
        importedRow.get("sideA")[0].get("profileId").textValue() == pending["Alias Nick"].profileId
        importedRow.get("powerA").intValue() == sidePowerSum([pending["Alias Nick"].profileId])
        importedRow.get("powerA").intValue() > 50   // the canonical profile's replay-derived power, not the default
        importedRow.get("powerB").intValue() == sidePowerSum([pending["Alias Aris"].profileId])
    }

    def "test_BV-129 the history power resolution batches ONE lookup for the whole page"() {
        given: "two recorded matches across 20 participants, reactions fully settled"
        def teamId = teamIdOf("admin-1", "FC Batch")
        (1..10).each { addMember("admin-1", "member-" + it, teamId) }
        playedMatch(teamId, "admin-1", 3, 1)
        playedMatch(teamId, "admin-1", 2, 2)
        settleRatings(10)

        when: "the whole page is read in one call, with the display-read calls logged on the spy"
        def calls = []
        org.mockito.Mockito.doAnswer { invocation ->
            calls << "aliases"
            invocation.callRealMethod()
        }.when(profileApi).ratingAliases(any())
        org.mockito.Mockito.doAnswer { invocation ->
            calls << "power"
            invocation.callRealMethod()
        }.when(profileApi).powerProfiles(any())
        def body = json.readTree(historyBody(teamId, "member-2"))

        then: "one alias read precedes ONE batched power read — never per-record lookups"
        body.size() == 2
        calls == ["aliases", "power"]
        and: "the totals are populated for every row"
        body.every { it.has("powerA") && it.has("powerB") }
    }

    // --- helpers -----------------------------------------------------------

    String joinClaimer(String teamId) {
        def invite = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account("admin-1")))
                .andExpect(status().isCreated()).andReturn().response.contentAsString)
        mvc.perform(post("/api/teams/" + teamId + "/join/" + invite.get("rawToken").textValue())
                .with(JwtSupport.account("history-claimer")))
                .andExpect(status().isCreated())
        return "history-claimer"
    }

    Map importPending(String admin, String teamId, List<String> names) {
        json.readTree(mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(admin))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: names.collect { [fullName: it, phone: "+3069455500" + phoneSeq.incrementAndGet()] }])))
                .andExpect(status().isOk())
                .andReturn().response.contentAsString).get("imported").toList()
                .collectEntries { [it.get("fullName").textValue(),
                                   [profileId: it.get("profileId").textValue(), claimCode: it.get("claimCode").textValue()]] }
    }

    String profileIdForClaimer(String account, String teamId) {
        json.readTree(mvc.perform(get("/api/teams/" + teamId)
                .with(JwtSupport.account(account)))
                .andExpect(status().isOk()).andReturn().response.contentAsString).get("members")
                .find { it.get("mine").booleanValue() }.get("profileId").textValue()
    }
}
