package com.decoupledx.teammanagement.team

import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Black-box integration over real PostgreSQL: the admin BATCH player import
 * (FEAT-003, plan v2) — the PHONE is the required identity of a row
 * (canonical REQ-15 semantics); same-team phone duplicates SKIP the row and
 * the batch proceeds (REQ-13), intra-batch phone duplicates skip, off-team
 * profiles ATTACH as membership-only (D6: claimed/unclaimed — the existing
 * claim link stays untouched), pre-existing off-team conflicts surface as
 * the interactive D9 warning (409 + phoneConflicts) until confirmed, raw
 * claim codes ride the response exactly once for NEW profiles only, the
 * per-team import lock serializes both endpoints (D11), and the existing
 * claim/reroll/pending/removal machinery applies unchanged.
 *
 * The bounds are pinned LOW for this spec (max-players 3, max-bytes 1 KB) so
 * the rejection paths stay cheap: every successful batch here stays ≤ 3.
 */
@AutoConfigureMockMvc
class TeamMemberImportIntegrationSpec extends PostgresIntegrationSpec {

    private static final String ADMIN = "import-admin"
    private static final String MEMBER = "import-member"

    @Autowired
    MockMvc mvc

    @Autowired
    ObjectMapper json

    @DynamicPropertySource
    static void importBounds(DynamicPropertyRegistry registry) {
        registry.add("app.import.max-players", { 3 })
        registry.add("app.import.max-bytes", { 1024L })
    }

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    private void importPlayersFor(String account, String teamId, List<String> names) {
        mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: names.collect {
                    [fullName: it, phone: "+3069455500" + (it.hashCode() % 89 + 11)]
                }]))).andExpect(status().isOk())
    }

    // --- fixtures -----------------------------------------------------------

    String teamIdOf(String account, String name) {
        def body = mvc.perform(post("/api/teams").with(JwtSupport.account(account))
                .contentType("application/json").content('{"name":"' + name + '"}'))
                .andExpect(status().isCreated())
                .andReturn().response.contentAsString
        json.readTree(body).get("teamId").textValue()
    }

    /** Batch import; returns the parsed response (asserting status). */
    Map importMembers(String account, String teamId, List<Map> players, int status = 200,
                      boolean confirmPhoneConflicts = false) {
        def response = mvc.perform(post("/api/teams/" + teamId + "/members/import")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: players, confirmPhoneConflicts: confirmPhoneConflicts])))
                .andReturn().response
        assert response.status == status
        response.contentAsByteArray.length == 0 ? [:] : json.readValue(response.contentAsByteArray, Map)
    }

    Map teamView(String account, String teamId) {
        json.readValue(mvc.perform(get("/api/teams/" + teamId).with(JwtSupport.account(account)))
                .andExpect(status().isOk()).andReturn().response.contentAsByteArray, Map)
    }

    List<Map> roster(String account, String teamId) {
        teamView(account, teamId).members as List
    }

    Map claim(String account, String rawToken, int status = 200) {
        def response = mvc.perform(post("/api/claims").with(JwtSupport.account(account))
                .contentType("application/json")
                .content(json.writeValueAsBytes([claimToken: rawToken])))
                .andReturn().response
        assert response.status == status
        response.contentAsByteArray.length == 0 ? [:] : json.readValue(response.contentAsByteArray, Map)
    }

    Map reroll(String account, String teamId, String profileId, int status = 200) {
        def response = mvc.perform(post("/api/teams/" + teamId + "/members/" + profileId + "/claim-link")
                .with(JwtSupport.account(account)))
                .andReturn().response
        assert response.status == status
        json.readValue(response.contentAsByteArray, Map)
    }

    /** One pending member on ANOTHER team (claimed or unclaimed). */
    Map otherTeamMember(String otherTeam, String name, String phone) {
        def issued = importMembers(ADMIN, otherTeam, [[fullName: name, phone: phone]])
        assert issued.importedCount == 1
        issued.imported[0]
    }

    // --- scenarios ----------------------------------------------------------

    def "batch import creates ordinary members with unclaimed profiles and one-time claim codes (BV-001)"() {
        given: "a team with its admin"
        def teamId = teamIdOf(ADMIN, "FC Import")

        when:
        def outcome = importMembers(ADMIN, teamId, [
                [fullName: "Nick F", phone: "+30 694 555 0001"],
                [fullName: "Aris K", phone: "+306945550002",
                 preferredPositions: ["GK", "DEFENDER"]]])

        then: "the response carries the counts and per-player ids + the RAW claim code once"
        outcome.importedCount == 2
        outcome.skippedCount == 0
        outcome.imported*.fullName == ["Nick F", "Aris K"]
        outcome.imported*.profileId.every { it != null }
        outcome.imported*.claimCode.every { it != null }
        and: "both are ordinary unclaimed members (pending pill keys off claimed=false)"
        def roster = roster(ADMIN, teamId)
        roster.size() == 3
        def imported = roster.findAll { it.profileId in outcome.imported*.profileId }
        imported.every { !it.claimed && it.admin == false }
        imported*.phone as Set == ["+306945550001", "+306945550002"] as Set // canonical storage (BV-029)
        def aris = imported.find { it.fullName == "Aris K" }
        aris.preferredPositions == ["GK", "DEFENDER"]
        and: "the codes exist only as hashes at rest"
        jdbc.queryForObject("""
                SELECT count(*) FROM player_profiles WHERE claim_token_hash IN (?, ?)
                """, Integer, outcome.imported[0].claimCode, outcome.imported[1].claimCode) == 0
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE claim_token_hash IS NOT NULL",
                Integer) == 2
    }

    def "an imported member's claim code works exactly once through the existing claim machinery (BV-002)"() {
        given: "an imported unclaimed member"
        def teamId = teamIdOf(ADMIN, "FC Claim")
        def outcome = importMembers(ADMIN, teamId, [[fullName: "Nick F", phone: "+306945550001"]])
        def code = outcome.imported[0].claimCode

        expect: "the first claim links the account"
        claim(MEMBER, code).fullName == "Nick F"
        roster(MEMBER, teamId).find { it.fullName == "Nick F" }.claimed == true
        and: "the replay is honestly rejected"
        claim(MEMBER, code, 404).title == "CLAIM_TOKEN_UNKNOWN"
    }

    def "rerolling an imported member's claim link kills the previous code (BV-003)"() {
        given: "an imported unclaimed member and a reroll through the existing machinery"
        def teamId = teamIdOf(ADMIN, "FC Reroll")
        def outcome = importMembers(ADMIN, teamId, [[fullName: "Nick F", phone: "+306945550001"]])
        def profileId = outcome.imported[0].profileId
        def previous = outcome.imported[0].claimCode

        when:
        def refreshed = reroll(ADMIN, teamId, profileId)

        then: "the previous link is dead, the new raw code rides the response once"
        refreshed.claimToken != previous
        claim(MEMBER, previous, 404).title == "CLAIM_TOKEN_UNKNOWN"
        claim(MEMBER, refreshed.claimToken).fullName == "Nick F"
    }

    def "a same-team phone duplicate is SKIPPED and the batch proceeds (BV-024)"() {
        given: "a team whose member was imported earlier (claim link captured)"
        def teamId = teamIdOf(ADMIN, "FC Skip")
        def existing = importMembers(ADMIN, teamId,
                [[fullName: "Nick F", phone: "+306945550001"]]).imported[0]
        def storedHash = jdbc.queryForObject(
                "SELECT claim_token_hash FROM player_profiles WHERE id = ?",
                String, UUID.fromString(existing.profileId))

        when: "a batch mixing a new player and the existing member's phone (any name)"
        def outcome = importMembers(ADMIN, teamId, [
                [fullName: "New Guy", phone: "+306945550002"],
                [fullName: "Whatever", phone: "+306945550001"]])

        then: "one row imported, one skipped — no code for the skipped row"
        outcome.importedCount == 1
        outcome.skippedCount == 1
        outcome.imported*.fullName == ["New Guy"]
        outcome.imported[0].claimCode != null
        and: "no second profile row and no claim-token rewrite for the skipped phone"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE phone = ?",
                Integer, "+306945550001") == 1
        jdbc.queryForObject("SELECT claim_token_hash FROM player_profiles WHERE id = ?",
                String, UUID.fromString(existing.profileId)) == storedHash
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ?",
                Integer, UUID.fromString(teamId)) == 3
    }

    def "an intra-batch duplicate phone imports once and skips the repeats — name is not identity (BV-025)"() {
        given: "a team and a batch repeating one phone under different names"
        def teamId = teamIdOf(ADMIN, "FC Dupe")

        when:
        def outcome = importMembers(ADMIN, teamId, [
                [fullName: "Nick F", phone: "+306945550003"],
                [fullName: "Different Name", phone: "+306945550003"]])

        then:
        outcome.importedCount == 1
        outcome.skippedCount == 1
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE phone = ?",
                Integer, "+306945550003") == 1
        and: "the name-conflict rejection is retired — no whole-batch 409 anywhere"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 2
    }

    def "a claimed profile from ANOTHER team attaches as membership-only, with no claim code (BV-026)"() {
        given: "a pending profile on another team, claimed by its player, and a fresh target team"
        def otherTeam = teamIdOf(ADMIN, "FC Other")
        def member = otherTeamMember(otherTeam, "Reused Name", "+306945550004")
        claim(MEMBER, member.claimCode)
        def teamId = teamIdOf(ADMIN, "FC Attach")

        when: "the target team imports the claimed profile's phone — the D9 warning applies first"
        def warning = importMembers(ADMIN, teamId, [[fullName: "Reused Name", phone: "+306945550004"]], 409)

        then: "the duplicates payload names the phone + team + claimed flag"
        warning.title == "IMPORT_PHONE_CONFLICT"
        warning.phoneConflicts[0].phone == "+306945550004"
        warning.phoneConflicts[0].claimed == true

        when: "the confirmed re-submit treats the conflict as existing (attach)"
        def outcome = importMembers(ADMIN, teamId, [[fullName: "Reused Name", phone: "+306945550004"]],
                200, true)

        then: "the row counts as imported (a membership WAS imported) but mints NO code"
        outcome.importedCount == 1
        outcome.skippedCount == 0
        outcome.imported[0].profileId == member.profileId
        outcome.imported[0].claimCode == null
        and: "the new membership points at the EXISTING profile; the account linkage is untouched"
        def roster = roster(ADMIN, teamId)
        roster.find { it.profileId == member.profileId }.fullName == "Reused Name"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE phone = ?",
                Integer, "+306945550004") == 1
        jdbc.queryForObject("""
                SELECT count(*) FROM team_memberships WHERE profile_id = ?
                """, Integer, UUID.fromString(member.profileId)) == 2
    }

    def "an UNCLAIMED cross-team profile attaches without minting or rewriting its claim token (BV-027)"() {
        given: "an unclaimed (pending) profile on another team with one active claim link"
        def otherTeam = teamIdOf(ADMIN, "FC Pending Elsewhere")
        def member = otherTeamMember(otherTeam, "Pending Elsewhere", "+306945550005")
        def teamId = teamIdOf(ADMIN, "FC Attach Pending")

        when: "the warning, then the confirmed attach"
        importMembers(ADMIN, teamId, [[fullName: "Pending Elsewhere", phone: "+306945550005"]], 409)
        def outcome = importMembers(ADMIN, teamId, [[fullName: "Pending Elsewhere", phone: "+306945550005"]],
                200, true)

        then: "the membership attaches, no new code, and the OLD claim token still claims the profile"
        outcome.importedCount == 1
        outcome.imported[0].claimCode == null
        claim(MEMBER, member.claimCode).fullName == "Pending Elsewhere"
        and: "no claim-token rewrite happened on the attached profile"
        jdbc.queryForObject("""
                SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?
                """, Integer, UUID.fromString(teamId), UUID.fromString(member.profileId)) == 1
    }

    def "a pre-existing off-team phone surfaces the interactive warning; confirming imports the rest (D9/BV-029)"() {
        given: "a claimed profile on another team and a fresh target team"
        def otherTeam = teamIdOf(ADMIN, "FC Conflict Other")
        def member = otherTeamMember(otherTeam, "Taken Phone", "+306945550006")
        claim(MEMBER, member.claimCode)
        def teamId = teamIdOf(ADMIN, "FC Conflict")

        when: "the first submit hits a pre-existing off-team phone"
        def failure = importMembers(ADMIN, teamId, [
                [fullName: "New Guy", phone: "+306945550007"],
                [fullName: "Taken Phone", phone: "+306945550006"]], 409)

        then: "the honest 409 carries the duplicates payload (phone + team + claimed)"
        failure.title == "IMPORT_PHONE_CONFLICT"
        failure.phoneConflicts.size() == 1
        failure.phoneConflicts[0].phone == "+306945550006"
        failure.phoneConflicts[0].teamName == "FC Conflict Other"
        failure.phoneConflicts[0].claimed == true
        and: "nothing was written — all-or-nothing until the admin decides"
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ?",
                Integer, UUID.fromString(teamId)) == 1

        when: "the confirmed re-submit treats the conflicting phone as existing (attach)"
        def outcome = importMembers(ADMIN, teamId, [
                [fullName: "New Guy", phone: "+306945550007"],
                [fullName: "Taken Phone", phone: "+306945550006"]], 200, true)

        then: "the new profile imports AND the conflict attaches — no second profile row"
        outcome.importedCount == 2
        outcome.skippedCount == 0
        outcome.imported.find { it.profileId == member.profileId }.claimCode == null
        outcome.imported.find { it.profileId != member.profileId }.claimCode != null
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE phone = ?",
                Integer, "+306945550006") == 1
    }

    def "canonical phone normalization applies to the import AND the single-add flow (BV-029)"() {
        given: "a team"
        def teamId = teamIdOf(ADMIN, "FC Canonical")

        when: "the import normalizes 00-prefixes and separators on write"
        def outcome = importMembers(ADMIN, teamId, [
                [fullName: "Nick F", phone: "0030 694 555 001"],
                [fullName: "Aris K", phone: "+48 600-000-002"]])

        then: "the stored values are canonical +<digits>"
        def phones = jdbc.queryForList("SELECT phone FROM player_profiles WHERE phone IS NOT NULL", String)
        phones as Set == ["+30694555001", "+48600000002"] as Set
        and: "the single-add flow enforces the same country-code rule"
        def rejected = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(ADMIN))
                .contentType("application/json")
                .content('{"fullName":"Petros M","phone":"600000003"}')).andReturn().response
        rejected.status == 400
        json.readValue(rejected.contentAsByteArray, Map).title == "PHONE_FIELD_INVALID"
        and: "a same-normalized phone on single-add is the honest business conflict"
        def taken = mvc.perform(post("/api/teams/" + teamId + "/members")
                .with(JwtSupport.account(ADMIN))
                .contentType("application/json")
                .content('{"fullName":"Petros M","phone":"+48600000002"}')).andReturn().response
        taken.status == 409
        json.readValue(taken.contentAsByteArray, Map).title == "PHONE_TAKEN"
    }

    def "a non-admin is rejected and validation failures name the row — nothing written (BV-005)"() {
        given: "a team with a plain member"
        def teamId = teamIdOf(ADMIN, "FC Gate")
        def invite = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account(ADMIN))).andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("rawToken").textValue()
        mvc.perform(post("/api/teams/" + teamId + "/join/" + invite).with(JwtSupport.account(MEMBER)))
                .andExpect(status().isCreated())

        expect: "the member attempt is a 403 before anything else"
        importMembers(MEMBER, teamId, [[fullName: "Nick F", phone: "+306945550001"]], 403)
                .title == "NOT_TEAM_ADMIN"
        and: "a blank name, a missing phone and a malformed phone are friendly 400s naming the row"
        importMembers(ADMIN, teamId, [[fullName: "   ", phone: "+306945550001"]], 400)
                .title == "VALIDATION_FAILED"
        importMembers(ADMIN, teamId, [[fullName: "Nick F"]], 400).detail.contains("Row 1")
        importMembers(ADMIN, teamId, [[fullName: "Nick F", phone: "   "]], 400).detail.contains("Row 1")
        importMembers(ADMIN, teamId, [[fullName: "Nick F", phone: "694555"]], 400).detail.contains("Row 1")
        and: "nothing was written beyond the joined member"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 2
        jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer) == 2
    }

    def "an oversized batch or payload is rejected with a friendly 400 before any write (BV-006)"() {
        given: "a team and the pinned bounds (3 players / 1 KB)"
        def teamId = teamIdOf(ADMIN, "FC Bounds")

        when: "one player beyond the roster bound"
        def oversized = importMembers(ADMIN, teamId,
                (1..4).collect { [fullName: "Player " + it, phone: "+3069455500" + it] }, 400)

        then:
        oversized.title == "IMPORT_BATCH_TOO_LARGE"
        and: "a payload beyond the byte bound"
        def huge = post("/api/teams/" + teamId + "/members/import").with(JwtSupport.account(ADMIN))
                .contentType("application/json")
                .content(json.writeValueAsBytes([players: [[fullName: "N", phone: "x" * 2000]]]))
        mvc.perform(huge).andReturn().response.status == 400
        and: "nothing was written"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles", Integer) == 1
        jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer) == 1
    }

    def "claiming with an account that already has a profile MERGES — imported results keep rating the right person (BV-020)"() {
        given: "a team whose claimer already has a profile (joined via invite)"
        def teamId = teamIdOf(ADMIN, "FC Merge")
        def invite = json.readTree(mvc.perform(post("/api/teams/" + teamId + "/invites")
                .with(JwtSupport.account(ADMIN))).andExpect(status().isCreated())
                .andReturn().response.contentAsString).get("rawToken").textValue()
        mvc.perform(post("/api/teams/" + teamId + "/join/" + invite).with(JwtSupport.account(MEMBER)))
                .andExpect(status().isCreated())
        def claimerProfileId = UUID.fromString(roster(MEMBER, teamId).find { it.mine }.profileId)
        and: "an imported unclaimed member whose completed game is imported against their profile"
        def outcome = importMembers(ADMIN, teamId, [[fullName: "Nick F", phone: "+306945550008"]])
        def code = outcome.imported[0].claimCode
        def importedProfileId = UUID.fromString(outcome.imported[0].profileId)
        importMatch(ADMIN, teamId, [[kickOff: "2026-03-01T18:00:00+01:00", scoreA: 3, scoreB: 1,
                                     sideA: ["Nick F"], sideB: ["Aris Unknown"]]])

        when: "the pre-profiled account claims the imported member's code"
        claim(MEMBER, code)

        then: "the placeholder is gone and the membership re-pointed"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE id = ?",
                Integer, importedProfileId) == 0
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ?",
                Integer, UUID.fromString(teamId)) == 2
        roster(MEMBER, teamId).findAll { it.claimed }.size() == 2
        and: "the imported result keeps rating the RIGHT person through the identity alias"
        jdbc.queryForObject("SELECT count(*) FROM player_rating_aliases WHERE former_id = ?",
                Integer, importedProfileId) == 1
        assert awaitReaction(10_000) {
            ratings.currentRatings([claimerProfileId]).ratings()
                    .find { it.profileId == claimerProfileId }.ratedAppearances() == 1
        }
    }

    def "one import at a time per team across BOTH endpoints — the loser is an honest 409 (BV-028)"() {
        given: "a team and a latch-coordinated players+matches import pair"
        def teamId = teamIdOf(ADMIN, "FC Lock")
        importPlayersFor(ADMIN, teamId, ["Nick F"])
        def playersPayload = [players: [[fullName: "Aris K", phone: "+306945550010"]]]
        def matchesPayload = [games: [[kickOff: "2026-03-01T18:00:00+01:00", scoreA: 3, scoreB: 1,
                                       sideA: ["Nick F"], sideB: ["Aris K"]]]]
        def ready = new CountDownLatch(2)
        def pool = Executors.newFixedThreadPool(2)
        def submit = { String path, Map payload ->
            ready.countDown()
            if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("requests did not overlap")
            mvc.perform(post("/api/teams/" + teamId + path)
                    .with(JwtSupport.account(ADMIN))
                    .contentType("application/json")
                    .content(json.writeValueAsBytes(payload))).andReturn().response
        }

        when:
        def results = [pool.submit({ submit("/members/import", playersPayload) } as Callable),
                       pool.submit({ submit("/matches/import", matchesPayload) } as Callable)]
                .collect { it.get(20, TimeUnit.SECONDS) }

        then: "exactly one import runs to completion; the other one is the busy lock"
        results*.status.sort() == [200, 409]
        def loser = json.readValue(results.find { it.status == 409 }.contentAsByteArray, Map)
        loser.title == "IMPORT_IN_PROGRESS"
        and: "the winner wrote its own rows only (no partial state)"
        results.find { it.status == 200 }.contentAsString.contains("importedCount")
        def playerRows = jdbc.queryForObject(
                "SELECT count(*) FROM player_profiles WHERE phone = ?", Integer, "+306945550010")
        def matchRows = jdbc.queryForObject("SELECT count(*) FROM match_results", Integer)
        [playerRows, matchRows] == [1, 0] || [playerRows, matchRows] == [0, 1]

        cleanup:
        pool.shutdownNow()
    }

    def "pending machinery applies unchanged: no promote before claim; removal hard-deletes (BV-021)"() {        given: "an imported unclaimed member whose completed match is imported (no Match row)"
        def teamId = teamIdOf(ADMIN, "FC Pending")
        def outcome = importMembers(ADMIN, teamId, [[fullName: "Nick F", phone: "+306945550009"]])
        def profileId = outcome.imported[0].profileId
        def code = outcome.imported[0].claimCode
        importMatch(ADMIN, teamId, [[kickOff: "2026-03-01T18:00:00+01:00", scoreA: 2, scoreB: 2,
                                     sideA: ["Nick F"], sideB: ["Aris Unknown"]]])

        expect: "promote is blocked until claimed"
        def promote = mvc.perform(post("/api/teams/" + teamId + "/members/" + profileId + "/promote")
                .with(JwtSupport.account(ADMIN))).andReturn().response
        promote.status == 409
        json.readValue(promote.contentAsByteArray, Map).title == "MEMBER_PENDING"
        and: "the imported COMPLETED match never blocks the removal (no unresolved Match)"
        mvc.perform(delete("/api/teams/" + teamId + "/members/" + profileId)
                .with(JwtSupport.account(ADMIN))).andExpect(status().isNoContent())
        and: "the profile is hard-deleted and the claim link died with it"
        jdbc.queryForObject("SELECT count(*) FROM player_profiles WHERE id = ?",
                Integer, UUID.fromString(profileId)) == 0
        claim(MEMBER, code, 404).title == "CLAIM_TOKEN_UNKNOWN"
    }

    // --- cross-module helpers (match import via the supported endpoint) -----

    @Autowired
    RankingRatingsApi ratings

    private Map importMatch(String account, String teamId, List<Map> games) {
        def response = mvc.perform(post("/api/teams/" + teamId + "/matches/import")
                .with(JwtSupport.account(account))
                .contentType("application/json")
                .content(json.writeValueAsBytes([games: games])))
                .andReturn().response
        assert response.status == 200
        json.readValue(response.contentAsByteArray, Map)
    }
}
