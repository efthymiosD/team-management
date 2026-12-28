package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.domain.port.MatchResultDataValue;
import com.decoupledx.teammanagement.match.domain.port.RatingFactDataValue;

record GuestSlots(long a, long b) {

    static MatchResultDataValue balanceAppResult(MatchResultDataValue result) {
        if (result.matchId() == null) {
            return result;
        }
        return balanceResult(result);
    }

    static MatchResultDataValue balanceResult(MatchResultDataValue result) {
        int namedA = (int) result.sides().stream().filter(side -> side.side() == ResultSide.A).count();
        GuestSlots balanced = balance(namedA, result.sides().size() - namedA, result.guestsA(), result.guestsB());
        return result.withGuests(balanced.a(), balanced.b());
    }

    static RatingFactDataValue balanceEligibleFact(RatingFactDataValue fact) {
        if (!fact.eligible()) {
            return fact;
        }
        GuestSlots balanced = balance(fact.sideA().size(), fact.sideB().size(), fact.guestsA(), fact.guestsB());
        return fact.withGuests(balanced.a(), balanced.b());
    }

    private static GuestSlots balance(int namedA, int namedB, long guestsA, long guestsB) {
        long totalA = namedA + guestsA;
        long totalB = namedB + guestsB;
        if (totalA == 0 || totalB == 0) {
            return new GuestSlots(guestsA, guestsB);
        }
        return new GuestSlots(guestsA + Math.max(0, totalB - totalA), guestsB + Math.max(0, totalA - totalB));
    }
}
