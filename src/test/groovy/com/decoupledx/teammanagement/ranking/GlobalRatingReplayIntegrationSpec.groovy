package com.decoupledx.teammanagement.ranking

import com.decoupledx.common.error.BusinessException
import com.decoupledx.common.event.DomainEventPublisher
import com.decoupledx.common.transaction.TransactionRunner
import com.decoupledx.teammanagement.TeamManagementApplication
import com.decoupledx.teammanagement.match.adapter.api.MatchRatingFactsApi
import com.decoupledx.teammanagement.match.adapter.api.ResultDeleted
import com.decoupledx.teammanagement.match.adapter.api.ResultEdited
import com.decoupledx.teammanagement.match.adapter.api.ResultRecorded
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.ranking.adapter.api.RankingRatingsApi
import com.decoupledx.teammanagement.season.adapter.api.SeasonApi
import com.decoupledx.teammanagement.testinfra.JwtSupport
import com.decoupledx.teammanagement.testinfra.PostgresIntegrationSpec
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.ObjectMapper

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@AutoConfigureMockMvc
class GlobalRatingReplayIntegrationSpec extends PostgresIntegrationSpec {

    private static final String CAPTAIN = "replay-captain"
    private static final OffsetDateTime FIRST = OffsetDateTime.parse("2026-08-27T18:00:00Z")
    private static final OffsetDateTime SECOND = FIRST.plusDays(1)
    private static final OffsetDateTime THIRD = SECOND.plusDays(1)
    private final java.util.concurrent.atomic.AtomicInteger phoneSeq = new java.util.concurrent.atomic.AtomicInteger()
    private static final String REV6_ELIGIBILITY = "explicit-eligibility-balanced-canonical-sides-v2"

    @Autowired MockMvc mvc
    @Autowired ObjectMapper json
    @Autowired PlayerProfileApi profiles
    @Autowired RankingRatingsApi ratings
    @Autowired MatchRatingFactsApi facts
    @Autowired SeasonApi seasons
    @Autowired TransactionRunner tx
    @Autowired DomainEventPublisher events

    void cleanup() {
        truncate("team_invites", "team_memberships", "player_profiles", "teams", "accounts")
    }

    def "test_BV-060_cross_team_correction_equals_clean_replay"() {
        given: "two teams share player B, and the later-played result is entered first"
        def (left, right) = [team("Left"), team("Right")]
        def (a, b, c) = roster(left, right)
        UUID earlier = kickoff(left, FIRST, [a, b])
        UUID later = kickoff(right, SECOND, [b, c])
        record(right, later, [b], [c], 3, 1)
        record(left, earlier, [a], [b], 3, 1)
        drain()
        def before = estimates([a, b, c])
        def otherStandings = standings(right)

        when:
        edit(left, earlier, 1, 3, 0)
        drain()
        def corrected = estimates([a, b, c])
        def (x, y, z) = roster(left, right)
        record(left, kickoff(left, FIRST, [x, y]), [x], [y], 1, 3)
        record(right, kickoff(right, SECOND, [y, z]), [y], [z], 3, 1)
        drain()

        then:
        corrected == estimates([x, y, z])
        corrected[2] != before[2]
        corrected.collect { it[0][2] } == [1, 2, 1]
        corrected[1][0][3] == SECOND.toInstant()
        standings(left)[a] == [1, 0, 0, 1, 0]
        standings(left)[b] == [1, 1, 0, 0, 3]
        !standings(left).containsKey(c)
        standings(right).subMap([b, c]) == otherStandings
        !standings(right).containsKey(a)
    }

    def "test_BV-061_delete_and_reverse_repeat_delivery_leave_only_initial_priors"() {
        given:
        UUID teamId = team("Only result")
        def (a, b) = [pending(teamId, "A"), pending(teamId, "B")]*.id
        UUID match = kickoff(teamId, FIRST, [a, b])
        Map result = record(teamId, match, [a], [b], 2, 0)
        edit(teamId, match, 1, 2, 0)
        drain()
        assert estimates([a, b]).every { it.size() == 2 }

        when:
        removeResult(teamId, match)
        drain()
        def deleted = ratings.currentRatings([a, b])
        def notice = eventArgs(result, teamId, match)
        deliver([new ResultDeleted(*notice), new ResultEdited(*notice), new ResultRecorded(*notice),
                 new ResultDeleted(*notice), new ResultEdited(*notice), new ResultRecorded(*notice)])
        def redelivered = ratings.currentRatings([a, b])

        then:
        deleted == redelivered
        deleted.publication().source().resultRevision() == 3
        deleted.ratings()*.profileId().toSet() == [a, b].toSet()
        deleted.ratings().every {
            it.projection() == null && it.mean() == 25d && it.sigma() == 25d / 3 && it.ratedAppearances() == 0
        }
        count("player_ratings") == 0
        standings(teamId).isEmpty()
    }

    def "test_BV-062_concurrent_cross_team_records_publish_whole_chronologies_once"() {
        given:
        def (left, right) = [team("First writer"), team("Second writer", "replay-second-captain")]
        def (a, b, c) = roster(left, right)
        UUID earlier = kickoff(left, FIRST, [a, b])
        UUID later = kickoff(right, SECOND, [b, c])
        def empty = ratings.refresh()
        def ready = new CountDownLatch(2)
        def pool = Executors.newFixedThreadPool(2)

        when: "both public writers contend for the same source guard"
        def writes = tx.run({
            facts.lockRevision()
            def tasks = [
                    pool.submit({ ready.countDown(); record(left, earlier, [a], [b], 2, 0) } as Callable<Map>),
                    pool.submit({
                        ready.countDown()
                        rawResult(right, later, [b], [c], 0, 1, "replay-second-captain")
                    } as Callable<Map>)
            ]
            assert ready.await(5, TimeUnit.SECONDS)
            assert awaitReaction(5000) {
                jdbc.execute("SELECT pg_stat_clear_snapshot()")
                jdbc.queryForObject("""
                        SELECT count(*) FROM pg_stat_activity
                        WHERE wait_event_type = 'Lock' AND query LIKE '%match_result_rating_revision%FOR UPDATE%'
                        """, Integer) >= 2
            }
            assert count("match_results") == 0
            assert count("player_ratings") == 0
            tasks
        } as Supplier).collect { it.get(10, TimeUnit.SECONDS) }
        drain()
        def published = ratings.currentRatings([a, b, c])
        def concurrent = estimates([a, b, c])
        def (x, y, z) = roster(left, right)
        rawResult(right, kickoff(right, SECOND, [y, z]), [y], [z], 0, 1, "replay-second-captain")
        record(left, kickoff(left, FIRST, [x, y]), [x], [y], 2, 0)
        drain()
        def clean = estimates([x, y, z])

        then:
        writes*.resultId.toSet().size() == 2
        published.publication().source().resultRevision() == empty.source().resultRevision() + 2
        published.ratings()*.projection()*.revision().toSet() == [published.publication().revision()].toSet()
        concurrent.collect { it*.getAt(2) } == [[1, 1], [2, 2], [1, 1]]
        concurrent == clean
        standings(left)[b] == [1, 0, 0, 1, 0]
        standings(right)[b] == [1, 0, 0, 1, 0]

        cleanup:
        pool?.shutdownNow()
    }

    def "test_BV-063_pending_history_merges_across_teams_without_rewriting_audit_or_counting_duplicates"() {
        given:
        UUID left = team("Pending team")
        UUID right = team("Claimant team", "replay-claimant")
        UUID canonical = profileOf("replay-claimant")
        Map invitation = pending(left, "Pending B")
        UUID old = invitation.id
        UUID a = pending(left, "A").id
        UUID c = pending(right, "C", "replay-claimant").id
        UUID earlier = kickoff(left, FIRST, [a, old])
        UUID later = kickoff(right, SECOND, [canonical, c])
        UUID duplicate = kickoff(right, THIRD, [canonical, old])
        record(left, earlier, [a], [old], 2, 0)
        rawResult(right, later, [canonical], [c], 3, 1, "replay-claimant")
        rawResult(right, duplicate, [canonical], [old], 1, 0, "replay-claimant")
        drain()
        def before = ratings.currentRatings([a, old, canonical, c])
        def audit = sourceAudit()
        jdbc.execute("""
                ALTER TABLE team_memberships ADD CONSTRAINT replay_test_block_claim
                CHECK (profile_id <> '${canonical}') NOT VALID
                """.toString())

        when: "Team's membership write fails after the alias and token changes"
        claim(invitation.token).andExpect(status().isConflict())

        then:
        ratings.currentRatings([a, old, canonical, c]) == before
        count("player_rating_aliases") == 0
        membership(left, old)
        !membership(left, canonical)
        sourceAudit() == audit

        when: "the same token is redeemed successfully after the failure is removed"
        jdbc.execute("ALTER TABLE team_memberships DROP CONSTRAINT replay_test_block_claim")
        def claimed = response(claim(invitation.token).andExpect(status().isOk()))
        drain()
        def merged = ratings.currentRatings([a, old, canonical, c])
        def mergedEstimates = estimates([a, canonical, c])
        def (x, y, z) = roster(left, right)
        record(left, kickoff(left, FIRST, [x, y]), [x], [y], 2, 0)
        rawResult(right, kickoff(right, SECOND, [y, z]), [y], [z], 3, 1, "replay-claimant")
        drain()

        then:
        claimed.profileId == canonical.toString()
        membership(left, canonical)
        !membership(left, old)
        profiles.profile(old) == null
        jdbc.queryForObject("SELECT canonical_id FROM player_rating_aliases WHERE former_id = ?", UUID, old) == canonical
        merged.publication().source().identityRevision() == before.publication().source().identityRevision() + 1
        merged.ratings()*.profileId().toSet() == [a, canonical, c].toSet()
        mergedEstimates == estimates([x, y, z])
        mergedEstimates[1]*.getAt(2) == [2, 2]
        jdbc.queryForObject("SELECT reason FROM player_rating_exclusions WHERE source_key = ?",
                String, "app:${duplicate}".toString()) == "DUPLICATE_CANONICAL_PARTICIPANT"
        sourceAudit().findAll { it.match_id in [earlier, later, duplicate] } == audit

        cleanup:
        jdbc.execute("ALTER TABLE team_memberships DROP CONSTRAINT IF EXISTS replay_test_block_claim")
    }

    def "test_BV-075_margin_only_edit_updates_weighted_downstream_and_reversal_restores_exact_values"() {
        given:
        def (left, right) = [team("Margin original"), team("Margin downstream")]
        def (a, b, c) = roster(left, right)
        UUID earlier = kickoff(left, FIRST, [a, b])
        record(left, earlier, [a], [b], 10, 9)
        record(right, kickoff(right, SECOND, [b, c]), [b], [c], 2, 0)
        drain()
        def narrow = estimates([a, b, c])
        def tables = [standings(left), standings(right), standings(left, "career_stats"), standings(right, "career_stats")]
        def initialPublication = ratings.currentRatings([a, b, c]).publication()

        when:
        edit(left, earlier, 10, 1, 0)
        drain()
        def wide = estimates([a, b, c])

        then:
        (0..2).every { wide[it][0] != narrow[it][0] && wide[it][1] == narrow[it][1] }
        [standings(left), standings(right), standings(left, "career_stats"), standings(right, "career_stats")] == tables
        ratings.currentRatings([a, b, c]).publication().source().resultRevision() ==
                initialPublication.source().resultRevision() + 1

        when:
        edit(left, earlier, 10, 9, 1)
        drain()

        then:
        estimates([a, b, c]) == narrow
        [standings(left), standings(right), standings(left, "career_stats"), standings(right, "career_stats")] == tables
    }

    def "test_BV-079_uneven_confirmation_rates_only_named_players_at_equal_side_strength"() {
        given:
        UUID teamId = team("Uneven confirmation")
        def ids = namedPlayers(teamId, 9)
        def (a, b) = [ids.take(4), ids.drop(4)]
        UUID match = kickoff(teamId, FIRST, ids)
        def peopleBefore = peopleCounts()

        when:
        def accepted = record(teamId, match, a, b, 10, 9)
        drain()

        then:
        resultSides(accepted, a, b, 1, 0)
        resultSides(readResult(teamId, match), a, b, 1, 0)
        factSides(ratingFacts(), a, b, 1, 0)
        storedGuests(match) == [1, 0]
        sourceAudit().collectEntries { [(it.profile_id): it.side] } ==
                a.collectEntries { [(it): "A"] } + b.collectEntries { [(it): "B"] }
        standings(teamId) == a.collectEntries { [(it): [1, 1, 0, 0, 3]] } +
                b.collectEntries { [(it): [1, 0, 0, 1, 0]] }
        standings(teamId, "career_stats") == standings(teamId)
        equalPriorEstimates(a, b)
        ratings.currentRatings(ids).ratings()*.profileId().toSet() == ids.toSet()
        peopleCounts() == peopleBefore
        count("result_sides") == 9
        count("player_ratings") == 18
        count("player_rating_exclusions") == 0
    }

    def "test_BV-080_confirmation_fills_only_the_shortfall_for_#namedA-v-#namedB"() {
        given:
        UUID teamId = team("Shortfall")
        def ids = namedPlayers(teamId, namedA + namedB)
        def (a, b) = [ids.take(namedA), ids.drop(namedA)]
        UUID match = kickoff(teamId, FIRST, ids)

        when:
        def accepted = record(teamId, match, a, b, 10, 9)
        drain()
        def published = ratings.currentRatings(ids)
        def firstFeed = ratingFacts()

        then:
        resultSides(accepted, a, b, guestsA, guestsB)
        resultSides(readResult(teamId, match), a, b, guestsA, guestsB)
        factSides(firstFeed, a, b, guestsA, guestsB)
        storedGuests(match) == [guestsA, guestsB]
        estimates(ids).every { it*.getAt(2) == [1, 1] }
        ratingFacts() == firstFeed
        ratings.refresh() == published.publication()
        ratings.currentRatings(ids) == published

        where:
        namedA | namedB | guestsA | guestsB
        5      | 4      | 0       | 1
        3      | 5      | 2       | 0
        4      | 4      | 0       | 0
    }

    def "test_BV-080_explicit_guests_count_first_and_are_not_rewritten_#knownA-#knownB"() {
        given:
        UUID teamId = team("Explicit guests")
        def ids = namedPlayers(teamId, 9)
        def (a, b) = [ids.take(4), ids.drop(4)]
        seasons.openSeasonForTeam(teamId)
        assert stageSyntheticResult(teamId, a, b, knownA, knownB)

        when:
        def feed = ratingFacts()
        def publication = ratings.refresh()

        then:
        factSides(feed, a, b, guestsA, guestsB)
        jdbc.queryForList("SELECT guests_a, guests_b FROM match_results WHERE dataset_id = 'synthetic-replay'")
                .collect { [it.guests_a, it.guests_b] } == [[knownA, knownB]]
        ratingFacts() == feed
        ratings.refresh() == publication
        estimates(ids).every { it*.getAt(2) == [1, 1] }
        count("result_sides") == 9
        count("player_ratings") == 18

        where:
        knownA | knownB | guestsA | guestsB
        1      | 0      | 1       | 0
        1      | 1      | 2       | 1
    }

    def "invalid submissions write nothing and a repeat still conflicts"() {
        given:
        UUID teamId = team("Invalid confirmation")
        def (a, b, c) = namedPlayers(teamId, 3)
        UUID outsider = pending(team("Other roster"), "Outside player").id
        UUID match = kickoff(teamId, FIRST, [a, b, c])
        ratings.refresh()
        def initial = ratings.currentRatings([a, b, c])
        def peopleBefore = peopleCounts()

        when:
        submitResult(teamId, match, [], [b, c], 10, 9)
                .andExpect(status().isBadRequest()).andExpect(jsonPath('$.title').value("RESULT_SIDES_INVALID"))
        submitResult(teamId, match, [outsider], [b, c], 10, 9)
                .andExpect(status().isBadRequest()).andExpect(jsonPath('$.title').value("RESULT_SIDES_INVALID"))
        submitResult(teamId, match, [a], [a, b], 10, 9)
                .andExpect(status().isBadRequest()).andExpect(jsonPath('$.title').value("RESULT_PARTICIPANT_DUPLICATED"))
        submitResult(teamId, match, [a], [b, c], -1, 9)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath('$.title').value("VALIDATION_FAILED"))

        then:
        ["match_results", "result_sides", "player_stats", "career_stats", "player_ratings", "event_publication"]
                .every { count(it) == 0 }
        ratingFacts().isEmpty()
        ratings.currentRatings([a, b, c]) == initial
        peopleCounts() == peopleBefore

        when:
        def accepted = record(teamId, match, [a], [b, c], 10, 9)
        drain()
        def published = ratings.currentRatings([a, b, c])
        def audit = sourceAudit()
        submitResult(teamId, match, [a], [b, c], 3, 0)
                .andExpect(status().isConflict()).andExpect(jsonPath('$.title').value("RESULT_ALREADY_RECORDED"))

        then:
        resultSides(accepted, [a], [b, c], 1, 0)
        readResult(teamId, match).subMap(["resultId", "scoreA", "scoreB", "version"]) ==
                accepted.subMap(["resultId", "scoreA", "scoreB", "version"])
        count("match_results") == 1
        storedGuests(match) == [1, 0]
        sourceAudit() == audit
        ratings.currentRatings([a, b, c]) == published
        count("event_publication") == 0
    }

    def "test_BV-081_old_uneven_result_rebuilds_without_rewriting_audit_and_survives_edit_and_delete"() {
        given:
        UUID teamId = team("Old uneven result")
        def ids = namedPlayers(teamId, 9)
        def (a, b) = [ids.take(4), ids.drop(4)]
        UUID match = kickoff(teamId, FIRST, ids)
        def result = record(teamId, match, a, b, 10, 9)
        drain()
        seedRev6UnevenPublication(match)
        def originalRow = storedResult(match)
        def originalSides = namedAudit()
        def previousRevision = publicationRevision()
        def resultRevision = ratingResultRevision()
        def tables = [standings(teamId), standings(teamId, "career_stats")]
        def peopleBefore = peopleCounts()

        when:
        ratings.currentRatings(ids)

        then:
        def stale = thrown(BusinessException)
        stale.errorCode().name() == "RATINGS_NOT_CURRENT"
        count("player_ratings") == 0
        count("player_rating_exclusions") == 1
        publicationRevision() == previousRevision

        when:
        def feed = ratingFacts()
        def rebuilt = ratings.refresh()
        def narrow = estimates(ids)
        def published = ratings.currentRatings(ids)

        then:
        factSides(feed, a, b, 1, 0)
        resultSides(readResult(teamId, match), a, b, 1, 0)
        equalPriorEstimates(a, b)
        rebuilt.revision() == previousRevision + 1
        rebuilt.source().resultRevision() == resultRevision
        rebuilt.source().eligibilityVersion() != REV6_ELIGIBILITY
        published.publication() == rebuilt
        published.ratings().every { it.projection().revision() == rebuilt.revision() }
        count("player_rating_exclusions") == 0
        storedResult(match) == originalRow
        namedAudit() == originalSides

        when:
        def notice = new ResultRecorded(*eventArgs(result, teamId, match))
        deliver([notice, notice])

        then:
        ratings.currentRatings(ids) == published
        estimates(ids) == narrow
        ratingFacts() == feed
        storedResult(match) == originalRow
        namedAudit() == originalSides

        when:
        def edited = edit(teamId, match, 10, 1, 0)
        drain()
        def wide = estimates(ids)

        then:
        resultSides(edited, a, b, 1, 0)
        factSides(ratingFacts(), a, b, 1, 0)
        edited.scoreA == 10 && edited.scoreB == 1 && edited.version == 1
        storedGuests(match) == [0, 0]
        namedAudit() == originalSides
        wide.indices.every { wide[it][0] != narrow[it][0] && wide[it][1] == narrow[it][1] }
        [standings(teamId), standings(teamId, "career_stats")] == tables

        when:
        removeResult(teamId, match)
        drain()
        def deleted = ratings.currentRatings(ids)

        then:
        ratingFacts().isEmpty()
        ["match_results", "result_sides", "player_ratings", "player_rating_exclusions"].every { count(it) == 0 }
        standings(teamId).isEmpty()
        standings(teamId, "career_stats").isEmpty()
        deleted.ratings()*.profileId().toSet() == ids.toSet()
        deleted.ratings().every { it.projection() == null && it.mean() == 25d && it.sigma() == 25d / 3 &&
                it.ratedAppearances() == 0 }
        peopleCounts() == peopleBefore
    }

    def "guest padding does not override the #reason exclusion"() {
        given:
        UUID teamId = team("Still excluded")
        def ids = namedPlayers(teamId, 3)
        def a = emptySide ? [] : ids.take(1)
        def b = ids.drop(1)
        seasons.openSeasonForTeam(teamId)
        assert stageSyntheticResult(teamId, a, b, 0, 0, eligible)

        when:
        ratings.refresh()

        then:
        factSides(ratingFacts(), a, b, 0, 0)
        jdbc.queryForObject("SELECT reason FROM player_rating_exclusions WHERE source_key = 'dataset:synthetic-replay:1'",
                String) == reason
        count("player_ratings") == 0

        where:
        emptySide | eligible | reason
        true      | true     | "EMPTY_SIDE"
        false     | false    | "INELIGIBLE"
    }

    def "test_BV-076_synthetic_reimport_restart_version_change_and_failed_publication_are_atomic"() {
        given:
        UUID teamId = team("Synthetic replay")
        def (a, b) = [pending(teamId, "A"), pending(teamId, "B")]*.id
        UUID match = kickoff(teamId, FIRST, [a, b])
        record(teamId, match, [a], [b], 10, 9)
        drain()
        def audit = sourceAudit()
        boolean installed = stageSyntheticResult(teamId, a, b)
        def firstFeed = ratingFacts()
        def first = ratings.refresh()
        def firstEstimates = estimates([a, b])
        assert firstEstimates.every { it*.getAt(2) == [2, 2] }

        when:
        deleteSyntheticResult()
        def deleted = ratings.refresh()
        assert estimates([a, b]).every { it*.getAt(2) == [1, 1] }
        boolean restored = stageSyntheticResult(teamId, a, b)
        boolean duplicate = stageSyntheticResult(teamId, a, b)
        def reimported = ratings.refresh()

        then:
        installed && restored && !duplicate
        ratingFacts() == firstFeed
        firstFeed.last().sourceKey() == "dataset:synthetic-replay:1"
        firstFeed.last().guestsA() == 1
        firstFeed.last().guestsB() == 1
        reimported.source().resultRevision() == deleted.source().resultRevision() + 1
        estimates([a, b]) == firstEstimates
        sourceAudit() == audit
        ratings.refresh() == reimported

        when: "a valid source write makes the view stale, then the final publication statement fails"
        deleteSyntheticResult()
        jdbc.execute("""
                ALTER TABLE player_rating_publication ADD CONSTRAINT replay_test_block_publication
                CHECK (revision <= ${reimported.revision()}) NOT VALID
                """.toString())
        ratings.refresh()

        then:
        thrown(DataIntegrityViolationException)
        estimates([a, b]) == firstEstimates
        publicationRevision() == reimported.revision()
        sourceAudit() == audit

        when:
        ratings.currentRatings([a, b])

        then:
        def stale = thrown(BusinessException)
        stale.errorCode().name() == "RATINGS_NOT_CURRENT"

        when: "an actual application restart recovers the missed source change under new immutable parameters"
        jdbc.execute("ALTER TABLE player_rating_publication DROP CONSTRAINT replay_test_block_publication")
        def recovered = restartWithMarginWeight("0.90", [a, b])

        then:
        recovered.publication().revision() == reimported.revision() + 1
        recovered.publication().source().resultRevision() == reimported.source().resultRevision() + 1
        recovered.publication().source().modelVersion() != first.source().modelVersion()
        recovered.ratings().every { it.ratedAppearances() == 1 }
        recovered.ratings().every { it.projection().revision() == recovered.publication().revision() }
        sourceAudit() == audit

        when: "another restart on the same source and version"
        def restarted = restartWithMarginWeight("0.90", [a, b])

        then:
        restarted == recovered
        publicationRevision() == recovered.publication().revision()

        cleanup:
        jdbc.execute("ALTER TABLE player_rating_publication DROP CONSTRAINT IF EXISTS replay_test_block_publication")
    }

    def "same-instant facts cross the keyset boundary and readers see the old projection until commit"() {
        given:
        UUID teamId = team("Keyset replay")
        def (a, b) = [pending(teamId, "A"), pending(teamId, "B")]*.id
        record(teamId, kickoff(teamId, FIRST, [a, b]), [a], [b], 10, 9)
        drain()
        def prior = ratings.currentRatings([a, b])
        insertSyntheticPage(teamId, a, b)
        def pages = tx.run({
            facts.lockRevision()
            def first = facts.pageAfter(null, null, 64)
            [first, facts.pageAfter(first.last().playedAt(), first.last().sourceKey(), 64)]
        } as Supplier)
        def staged = new CountDownLatch(1)
        def commit = new CountDownLatch(1)
        def pool = Executors.newSingleThreadExecutor()

        when:
        def worker = pool.submit({
            tx.run({
                def publication = ratings.refresh()
                staged.countDown()
                assert commit.await(10, TimeUnit.SECONDS)
                publication
            } as Supplier)
        } as Callable)
        assert staged.await(10, TimeUnit.SECONDS)
        def visibleWhileStaged = profiles.ratingProfiles([a, b])
        def revisionWhileStaged = publicationRevision()
        commit.countDown()
        def newPublication = worker.get(10, TimeUnit.SECONDS)
        def visibleAfterCommit = ratings.currentRatings([a, b])

        then:
        pages*.size() == [64, 2]
        def tied = (pages.flatten()*.sourceKey())[1..65]
        tied == (1..65).collect { "dataset:synthetic-keyset:${it}".toString() }.sort()
        visibleWhileStaged == prior.ratings()
        revisionWhileStaged == prior.publication().revision()
        visibleAfterCommit.publication() == newPublication
        visibleAfterCommit.ratings().every {
            it.projection().revision() == newPublication.revision() && it.ratedAppearances() == 66
                    && it.projection().lastPlayedAt() == SECOND.toInstant()
        }
        count("player_ratings") == 4

        cleanup:
        commit?.countDown()
        pool?.shutdownNow()
    }

    private UUID team(String name, String actor = CAPTAIN) {
        UUID.fromString(response(mvc.perform(post("/api/teams").with(JwtSupport.account(actor))
                .contentType("application/json").content(json.writeValueAsString([name: name])))
                .andExpect(status().isCreated())).teamId)
    }

    private Map pending(UUID teamId, String name, String actor = CAPTAIN) {
        Map issued = response(mvc.perform(post("/api/teams/{teamId}/members", teamId)
                .with(JwtSupport.account(actor)).contentType("application/json")
                .content(json.writeValueAsString([fullName: name, phone: "+4860000000" + phoneSeq.incrementAndGet()])))
                .andExpect(status().isCreated()))
        [id: UUID.fromString(issued.profileId), token: issued.claimToken]
    }

    private List<UUID> roster(UUID left, UUID right) {
        UUID a = pending(left, "A").id
        UUID b = pending(left, "B").id
        UUID c = profiles.registerUnclaimedProfile("C", "+4860000000" + phoneSeq.incrementAndGet(), null, null, []).profileId()
        jdbc.update("INSERT INTO team_memberships (team_id, profile_id, role) VALUES (?, ?, 'PLAYER'), (?, ?, 'PLAYER')",
                right, b, right, c)
        [a, b, c]
    }

    private UUID profileOf(String actor) {
        profiles.profileIdForAccount(jdbc.queryForObject("SELECT account_id FROM accounts WHERE idp_subject = ?",
                UUID, actor))
    }

    private UUID kickoff(UUID teamId, OffsetDateTime at, List<UUID> ids) {
        UUID match = UUID.randomUUID()
        jdbc.update("""
                INSERT INTO matches (id, team_id, starts_at, voting_closes_at, status, ballot_state,
                    confirmed_size, confirmation_source, duration_minutes, created_by, locked_at)
                VALUES (?, ?, ?, ?, 'CONFIRMED', 'CLOSED', 10, 'AUTO', 90, ?, ?)
                """, match, teamId, at, at, actorId(), at)
        ids.each { id ->
            jdbc.update("""
                    INSERT INTO match_participant_snapshots (match_id, profile_id, full_name, voted_at)
                    VALUES (?, ?, ?, ?)
                    """, match, id, profiles.profile(id).fullName(), at.minusDays(1))
        }
        match
    }

    private Map record(UUID teamId, UUID match, List<UUID> sideA, List<UUID> sideB, int a, int b) {
        rawResult(teamId, match, sideA, sideB, a, b, CAPTAIN)
    }

    private Map rawResult(UUID teamId, UUID match, List<UUID> sideA, List<UUID> sideB, int a, int b, String actor) {
        response(submitResult(teamId, match, sideA, sideB, a, b, actor).andExpect(status().isCreated()))
    }

    private def submitResult(UUID teamId, UUID match, List<UUID> sideA, List<UUID> sideB,
                             int a, int b, String actor = CAPTAIN) {
        mvc.perform(post(resultRoute(teamId, match)).with(JwtSupport.account(actor))
                .contentType("application/json")
                .content(json.writeValueAsString([scoreA: a, scoreB: b, sideA: sideA, sideB: sideB])))
    }

    private Map readResult(UUID teamId, UUID match) {
        response(mvc.perform(get(resultRoute(teamId, match)).with(JwtSupport.account(CAPTAIN)))
                .andExpect(status().isOk()))
    }

    private Map edit(UUID teamId, UUID match, int a, int b, long version) {
        response(mvc.perform(put(resultRoute(teamId, match)).with(JwtSupport.account(CAPTAIN)).contentType("application/json")
                .content(json.writeValueAsString([scoreA: a, scoreB: b, version: version])))
                .andExpect(status().isOk()))
    }

    private void removeResult(UUID teamId, UUID match) {
        mvc.perform(delete(resultRoute(teamId, match)).with(JwtSupport.account(CAPTAIN)))
                .andExpect(status().isNoContent())
    }

    private static String resultRoute(UUID teamId, UUID match) {
        "/api/teams/${teamId}/matches/${match}/result"
    }

    private def claim(String token) {
        mvc.perform(post("/api/claims").with(JwtSupport.account("replay-claimant"))
                .contentType("application/json").content(json.writeValueAsString([claimToken: token])))
    }

    private List eventArgs(Map result, UUID teamId, UUID match) {
        [UUID.fromString(result.resultId), teamId, UUID.fromString(result.seasonId), match, null, null,
         actorId(), Instant.parse("2026-09-01T10:00:00Z")]
    }

    private void deliver(List notices) {
        notices.each { notice ->
            tx.run { events.publish(notice); null }
            drain()
        }
    }

    private UUID actorId() {
        jdbc.queryForObject("SELECT account_id FROM accounts WHERE idp_subject = ?", UUID, CAPTAIN)
    }

    private boolean membership(UUID teamId, UUID profileId) {
        jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND profile_id = ?",
                Integer, teamId, profileId) == 1
    }

    private Map response(def action) {
        json.readValue(action.andReturn().response.contentAsString, Map)
    }

    private Map standings(UUID teamId, String table = "player_stats") {
        jdbc.queryForList("SELECT profile_id, games, wins, draws, losses, points FROM ${table} WHERE team_id = ?",
                teamId).collectEntries { [(it.profile_id): [it.games, it.wins, it.draws, it.losses, it.points]] }
    }

    private List estimates(List<UUID> ids) {
        ids.collect { id ->
            jdbc.queryForList("""
                    SELECT mean, variance, rated_appearances, last_played_at FROM player_ratings
                    WHERE profile_id = ? ORDER BY projection DESC
                    """, id).collect { [it.mean, it.variance, it.rated_appearances, it.last_played_at.toInstant()] }
        }
    }

    private List sourceAudit() {
        jdbc.queryForList("""
                SELECT r.id, r.match_id, r.rating_source_key, r.played_at, r.played_zone, r.played_time_policy,
                       r.season_id, r.created_by, r.updated_by, r.score_a, r.score_b, s.profile_id, s.side, s.full_name
                FROM match_results r JOIN result_sides s ON s.result_id = r.id
                WHERE r.match_id IS NOT NULL ORDER BY r.played_at, r.rating_source_key, s.side, s.profile_id
                """)
    }

    private List<UUID> namedPlayers(UUID teamId, int size) {
        (1..size).collect { pending(teamId, "Named ${it}").id }
    }

    private List peopleCounts() {
        ["accounts", "player_profiles", "team_memberships"].collect { count(it) }
    }

    private static boolean resultSides(Map result, List<UUID> a, List<UUID> b, int guestsA, int guestsB) {
        assert result.sideA*.profileId.sort() == a*.toString().sort()
        assert result.sideB*.profileId.sort() == b*.toString().sort()
        assert [result.guestsA, result.guestsB] == [guestsA, guestsB]
        assert [result.headcountA, result.headcountB] == [a.size() + guestsA, b.size() + guestsB]
        true
    }

    private static boolean factSides(List feed, List<UUID> a, List<UUID> b, int guestsA, int guestsB) {
        assert feed.size() == 1
        def fact = feed.first()
        assert fact.sideA().toSet() == a.toSet()
        assert fact.sideB().toSet() == b.toSet()
        assert [fact.guestsA(), fact.guestsB()] == [guestsA, guestsB]
        true
    }

    private boolean equalPriorEstimates(List<UUID> a, List<UUID> b) {
        [[ids: a, weighted: 26.556611994852577d, classic: 26.965875696635408d],
         [ids: b, weighted: 50d - 26.556611994852577d, classic: 23.034124303364585d]].each { side ->
            estimates(side.ids).each { tracks ->
                assert tracks.size() == 2
                assert Math.abs(tracks[0][0] - side.weighted) <= 2e-10
                assert Math.abs(tracks[1][0] - side.classic) <= 2e-10
                assert Math.abs(tracks[0][1] - 66.59747410815088d) <= 2e-10
                assert Math.abs(tracks[1][1] - 65.84712416121485d) <= 2e-10
                assert tracks*.getAt(2) == [1, 1]
                assert tracks*.getAt(3) == [FIRST.toInstant(), FIRST.toInstant()]
            }
        }
        true
    }

    private Map storedResult(UUID match) {
        jdbc.queryForMap("SELECT * FROM match_results WHERE match_id = ?", match)
    }

    private List storedGuests(UUID match) {
        def row = storedResult(match)
        [row.guests_a, row.guests_b]
    }

    private List namedAudit() {
        jdbc.queryForList("SELECT * FROM result_sides ORDER BY result_id, side, profile_id")
    }

    private long ratingResultRevision() {
        jdbc.queryForObject("SELECT revision FROM match_result_rating_revision WHERE singleton", Long)
    }

    private void seedRev6UnevenPublication(UUID match) {
        tx.run {
            facts.lockRevision()
            assert jdbc.update("UPDATE match_results SET guests_a = 0, guests_b = 0 WHERE match_id = ?", match) == 1
            assert jdbc.update("DELETE FROM player_ratings") == 18
            assert jdbc.update("UPDATE player_rating_publication SET eligibility_version = ? WHERE singleton",
                    REV6_ELIGIBILITY) == 1
            assert jdbc.update("INSERT INTO player_rating_exclusions (source_key, reason) VALUES (?, ?)",
                    "app:${match}".toString(), "UNRESOLVED_UNEVEN_SIDES") == 1
            null
        }
    }

    private boolean stageSyntheticResult(UUID teamId, UUID a, UUID b) {
        stageSyntheticResult(teamId, [a], [b], 1, 1)
    }

    private boolean stageSyntheticResult(UUID teamId, List<UUID> a, List<UUID> b, int guestsA, int guestsB,
                                         boolean eligible = true) {
        tx.run({
            facts.lockRevision()
            UUID id = UUID.randomUUID()
            int inserted = jdbc.update("""
                    INSERT INTO match_results (id, team_id, season_id, dataset_id, source_row, score_a, score_b,
                        created_by, updated_by, updated_at, played_at, played_zone, played_time_policy,
                        rating_format, rating_eligible, guests_a, guests_b)
                    SELECT ?, team_id, id, 'synthetic-replay', 1, 0, 2, ?, ?, ?, ?,
                         'UTC', 'SYNTHETIC_UTC', 'SYNTHETIC', ?, ?, ?
                    FROM seasons WHERE team_id = ? AND ended_at IS NULL
                    ON CONFLICT (dataset_id, source_row) WHERE dataset_id IS NOT NULL AND source_row IS NOT NULL
                    DO NOTHING
                     """, id, actorId(), actorId(), SECOND, SECOND, eligible, guestsA, guestsB, teamId)
            if (inserted > 0) {
                ["A": a, "B": b].each { side, ids ->
                    ids.each { profileId ->
                        jdbc.update("""
                                INSERT INTO result_sides (result_id, profile_id, side, full_name)
                                VALUES (?, ?, ?, ?)
                                """, id, profileId, side, "Synthetic ${side}".toString())
                    }
                }
                advanceSyntheticRevision()
            }
            inserted == 1
        } as Supplier<Boolean>)
    }

    private void deleteSyntheticResult() {
        tx.run {
            facts.lockRevision()
            assert jdbc.update("DELETE FROM match_results WHERE dataset_id = 'synthetic-replay'") == 1
            advanceSyntheticRevision()
            null
        }
    }

    private void advanceSyntheticRevision() {
        jdbc.update("UPDATE match_result_rating_revision SET revision = revision + 1 WHERE singleton")
    }

    /// 65 same-instant rows, each on its OWN team — the team-scoped kick-off
    /// unique index (owner amendment) forbids one team holding the same
    /// played_at twice, but the GLOBAL keyset read still crosses the
    /// same-instant boundary (ties on played_at, distinct source keys).
    private void insertSyntheticPage(UUID teamId, UUID a, UUID b) {
        tx.run {
            facts.lockRevision()
            (1..65).each { n ->
                UUID syntheticTeam = UUID.randomUUID()
                jdbc.update("""
                        INSERT INTO teams (id, name, created_at, updated_at)
                        VALUES (?, ?, now(), now())
                        """, syntheticTeam, "Keyset replay page " + n)
                jdbc.update("INSERT INTO seasons (id, team_id, sequence) VALUES (?, ?, 1)",
                        UUID.randomUUID(), syntheticTeam)
                assert jdbc.update("""
                        INSERT INTO match_results (id, team_id, season_id, dataset_id, source_row,
                            score_a, score_b, created_by, updated_by, updated_at, played_at,
                            played_zone, played_time_policy, rating_format, rating_eligible)
                        SELECT gen_random_uuid(), team_id, id, 'synthetic-keyset', ?::int, 1, 1, ?, ?, ?, ?,
                            'UTC', 'SYNTHETIC_UTC', 'SYNTHETIC', true
                        FROM seasons WHERE team_id = ?
                        """, n as int, actorId(), actorId(), SECOND, SECOND, syntheticTeam) == 1
            }
            assert jdbc.update("""
                    INSERT INTO result_sides (result_id, profile_id, side, full_name)
                    SELECT id, slot.profile_id, slot.side, 'Synthetic'
                    FROM match_results CROSS JOIN (VALUES (?::uuid, 'A'), (?::uuid, 'B')) slot(profile_id, side)
                    WHERE dataset_id = 'synthetic-keyset'
                    """, a, b) == 130
            advanceSyntheticRevision()
            null
        }
    }

    private long publicationRevision() {
        jdbc.queryForObject("SELECT revision FROM player_rating_publication WHERE singleton", Long)
    }

    private List ratingFacts() {
        tx.run({
            facts.lockRevision()
            facts.pageAfter(null, null, 64)
        } as Supplier)
    }

    private def restartWithMarginWeight(String weight, List<UUID> ids) {
        def context = new SpringApplicationBuilder(TeamManagementApplication).run(
                "--server.port=0", "--app.security.issuer-uri=",
                "--spring.datasource.url=${POSTGRES.jdbcUrl}".toString(),
                "--spring.datasource.username=${POSTGRES.username}".toString(),
                "--spring.datasource.password=${POSTGRES.password}".toString(),
                "--app.uploads.dir=${TEST_UPLOADS_DIR}".toString(),
                "--app.player-power.min-weight=${weight}".toString())
        try {
            context.getBean(RankingRatingsApi).currentRatings(ids)
        } finally {
            context.close()
        }
    }

    private int count(String table) {
        jdbc.queryForObject("SELECT count(*) FROM ${table}", Integer)
    }

    private void drain() {
        assert awaitReaction(7000) { count("event_publication") == 0 }
    }
}
