package com.decoupledx.teammanagement.matchsides

import com.decoupledx.teammanagement.matchsides.domain.port.ShadowComparisonService
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo
import org.springframework.beans.factory.annotation.Autowired

class ShadowComparisonIntegrationSpec extends ProposalFixtures {

    @Autowired ShadowComparisonService shadow

    def "frozen policies evaluate recorded guest replacements with pre-match priors after the served ratings change"() {
        given:
        def squad = roster(4)
        def ids = squad.values().toList()
        def winners = ids.take(2).sort()
        UUID earlier = schedule(squad.keySet(), 10, FREEZE.minusDays(1))
        UUID match = confirmed(squad.keySet())
        clock.at(FREEZE)
        asAccount(CAPTAIN) { matches.recordResult(teamId, earlier, 6, 0, winners, ids.drop(2)) }
        ratings.refresh()
        def frozenPriors = profiles.ratingProfiles(ids).collectEntries {
            [(it.profileId()): new RatingEstimateInfo(it.mean(), it.variance())]
        }
        freezeDueBallots()
        def before = compare(match)
        def initialDraft = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }
        def initialPrior = profiles.initialRating()

        expect:
        before.status() == "CAPTURED"
        before.observedAt() == FREEZE.toInstant()
        before.referenceVersion() == "F-P16-v1"
        before.selection().candidateVersion() == "probability-bands-v1"
        before.selection().reference().sideA().toSet() == initialDraft.sideA().toSet()
        before.selection().reference().sideB().toSet() == initialDraft.sideB().toSet()
        before.selection().guestDefault() == initialPrior
        !before.resultAvailable() && before.paired() == null
        asAccount(squad.keySet().first()) { rejected { shadow.compare(teamId, match) } } == "NOT_TEAM_ADMIN"

        when:
        clock.at(UPCOMING.plusHours(2))
        def current = asAccount(CAPTAIN) { proposals.regenerate(teamId, match, initialDraft.revision()) }
        redeliver(match)
        def result = asAccount(CAPTAIN) {
            matches.recordResult(teamId, match, 5, 1, [ids[2]], winners, 1, 0)
        }
        ratings.refresh()
        def evaluated = compare(match)
        def expected = profiles.forecast(before.publication().source().modelVersion(),
                [frozenPriors[ids[2]], initialPrior], winners.collect { frozenPriors[it] })

        then:
        profiles.ratingProfiles(result.sideA()*.profileId()).first().mean() > frozenPriors[ids[2]].mean()
        evaluated.selection() == before.selection()
        evaluated.publication() == before.publication()
        evaluated.seed() == before.seed()
        evaluated.observedAt() == before.observedAt()
        evaluated.resultAvailable()
        evaluated.referenceLineupChanged() && evaluated.candidateLineupChanged() && evaluated.currentLineupChanged()
        !evaluated.missingActualPriors()
        evaluated.paired().forecast() == expected
        expected.aWins() < expected.bWins()
        evaluated.paired().forecast() != before.selection().referenceEvaluation().forecast()
        evaluated.paired().outcome() == 1
        evaluated.paired().expectedScoreSquaredError() > 0.25d
        evaluated.paired().brier() > 0
        asAccount(CAPTAIN) { proposals.proposal(teamId, match) } == current
        historyCount() == 0

        when:
        asAccount(CAPTAIN) { matches.deleteResult(teamId, match) }

        then:
        compare(match).selection() == before.selection()
        !compare(match).resultAvailable()
        compare(match).paired() == null
    }

    def "a named replacement outside the captured roster is never backfilled from a later estimate"() {
        given:
        UUID replacement = join(MEMBER)
        def squad = roster(2)
        UUID match = confirmed(squad.keySet())
        clock.at(FREEZE)
        freezeDueBallots()
        def draft = asAccount(CAPTAIN) { proposals.proposal(teamId, match) }

        when:
        clock.at(UPCOMING.plusHours(2))
        asAccount(CAPTAIN) { matches.recordResult(teamId, match, 0, 3, [replacement], draft.sideB()) }
        ratings.refresh()
        def comparison = compare(match)

        then:
        profiles.ratingProfiles([replacement]).first().projection() != null
        comparison.status() == "CAPTURED" && comparison.resultAvailable()
        comparison.referenceLineupChanged()
        comparison.missingActualPriors()
        comparison.paired() == null
    }

    private def compare(UUID match) {
        asAccount(CAPTAIN) { shadow.compare(teamId, match) }
    }
}
