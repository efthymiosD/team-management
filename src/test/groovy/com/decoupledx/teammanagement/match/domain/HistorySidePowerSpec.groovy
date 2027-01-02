package com.decoupledx.teammanagement.match.domain

import com.decoupledx.teammanagement.match.adapter.api.ResultParticipantInfo
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi
import com.decoupledx.teammanagement.playerprofile.adapter.api.PowerProfileInfo
import com.decoupledx.teammanagement.playerprofile.adapter.api.RatingEstimateInfo
import java.util.UUID
import spock.lang.Specification

import static org.mockito.ArgumentMatchers.anyCollection
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * FEAT-004 ST-02 domain invariants the integration specs cannot pin: the
 * alias-then-batch fill ordering (aliases resolved FIRST, then exactly ONE
 * batched display-power read over the canonical ids) and the guest-exclusion
 * side-total rule. Pure Mockito stubbing of the module API — no Spring.
 */
class HistorySidePowerSpec extends Specification {

    PlayerProfileApi profiles = mock(PlayerProfileApi)

    UUID id(String tag) { UUID.nameUUIDFromBytes(tag.bytes) }

    HistoryPowerResolver resolver() { new HistoryPowerResolver(profiles) }

    def "aliases resolve FIRST, then exactly ONE batched power read over the canonical ids"() {
        given:
        def retired = id("retired")
        def canonical = id("canonical")
        def live = id("live")
        def unknown = id("unknown")
        def calls = []
        List batchIds = null
        when(profiles.scoringPower(25d)).thenReturn(50d)
        when(profiles.initialRating()).thenReturn(new RatingEstimateInfo(25d, 8.33d))
        when(profiles.ratingAliases(anyCollection())).thenAnswer { invocation ->
            calls << "aliases"
            Map.of(retired, canonical)
        }
        when(profiles.powerProfiles(anyCollection())).thenAnswer { invocation ->
            calls << "power"
            batchIds = new ArrayList<>((Collection) invocation.getArgument(0))
            [new PowerProfileInfo(canonical, 71, []), new PowerProfileInfo(live, 55, [])]
        }

        when:
        def powers = resolver().resolve([retired, live, unknown])

        then: "the alias read precedes the single batched power read"
        calls == ["aliases", "power"]
        and: "the batch is the DISTINCT canonical id set (the retired id never reaches it)"
        batchIds.toSet() == [canonical, live, unknown].toSet()
        batchIds.size() == 3
        and: "the alias-target carries the canonical power, the unresolved id the configured default"
        powers[retired] == 71
        powers[live] == 55
        powers[unknown] == 50
    }

    def "guest slots contribute nothing and a guest-only side carries NO total"() {
        given:
        when(profiles.scoringPower(25d)).thenReturn(50d)
        when(profiles.initialRating()).thenReturn(new RatingEstimateInfo(25d, 8.33d))
        when(profiles.ratingAliases(anyCollection())).thenReturn(Map.of())
        when(profiles.powerProfiles(anyCollection())).thenReturn([new PowerProfileInfo(id("p1"), 55, [])])
        def resolver = resolver()
        def named = id("p1")
        def powers = resolver.resolve([named])

        expect: "a named participant next to guest slots sums ONLY the named player"
        resolver.sideTotal([new ResultParticipantInfo(named, "P1"),
                            new ResultParticipantInfo(null, "Guest 1"),
                            new ResultParticipantInfo(null, "Guest 2")], powers) == powers[named]

        and: "a guest-only side has no total at all"
        resolver.sideTotal([new ResultParticipantInfo(null, "Guest 1"),
                            new ResultParticipantInfo(null, "Guest 2")], powers) == null
        and: "an empty side has no total either"
        resolver.sideTotal([], powers) == null
    }

    def "an unresolved participant contributes the configured default to the side total"() {
        given:
        when(profiles.scoringPower(25d)).thenReturn(60d)
        when(profiles.initialRating()).thenReturn(new RatingEstimateInfo(25d, 8.33d))
        when(profiles.ratingAliases(anyCollection())).thenReturn(Map.of())
        when(profiles.powerProfiles(anyCollection())).thenReturn([
                new PowerProfileInfo(id("known"), 70, [])
        ])
        def resolver = resolver()
        def powers = resolver.resolve([id("known"), id("ghost")])

        expect:
        resolver.sideTotal([new ResultParticipantInfo(id("known"), "K"),
                            new ResultParticipantInfo(id("ghost"), "G")], powers) == 130
    }
}
