package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.RecordedSideDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import com.decoupledx.teammanagement.team.adapter.api.TeamMemberInfo;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class ResultLineup {

    private final List<RecordedSideDataValue> sides;

    private ResultLineup(List<RecordedSideDataValue> sides, Predicate<UUID> eligible) {
        Set<UUID> seen = new HashSet<>();
        for (var player : sides) {
            if (!eligible.test(player.profileId()) || player.side() == null) {
                throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
            }
            if (!seen.add(player.profileId())) {
                throw new BusinessException(ErrorCode.RESULT_PARTICIPANT_DUPLICATED);
            }
        }
        this.sides = List.copyOf(sides);
    }

    static ResultLineup actual(List<MatchParticipantInfo> snapshot, List<TeamMemberInfo> members,
            List<UUID> sideA, List<UUID> sideB, int guestsA, int guestsB, int maxGuests) {
        requireOccupiedSide(sideA, guestsA, maxGuests);
        requireOccupiedSide(sideB, guestsB, maxGuests);
        Map<UUID, String> roster = new HashMap<>();
        for (var member : members) {
            roster.put(member.profileId(), member.fullName());
        }
        for (var participant : snapshot) {
            roster.put(participant.profileId(), participant.fullName());
        }
        var sides = Stream.concat(sideA.stream().map(id -> new RecordedSideDataValue(id, ResultSide.A, roster.get(id))),
                sideB.stream().map(id -> new RecordedSideDataValue(id, ResultSide.B, roster.get(id)))).toList();
        return new ResultLineup(sides, roster::containsKey);
    }

    private static void requireOccupiedSide(List<UUID> named, int guests, int maxGuests) {
        if (named == null || guests < 0 || guests > maxGuests || (named.isEmpty() && guests == 0)) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
    }

    static ResultLineup imported(List<RecordedSideDataValue> sides) {
        if (sides.stream().noneMatch(player -> player.side() == ResultSide.A)
                || sides.stream().noneMatch(player -> player.side() == ResultSide.B)) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
        return new ResultLineup(sides, Objects::nonNull);
    }

    List<RecordedSideDataValue> sides() {
        return sides;
    }
}
