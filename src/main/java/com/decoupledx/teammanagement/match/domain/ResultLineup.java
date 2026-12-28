package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.teammanagement.match.adapter.api.MatchParticipantInfo;
import com.decoupledx.teammanagement.match.domain.port.RecordedSideDataValue;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class ResultLineup {

    private final List<RecordedSideDataValue> sides;

    private ResultLineup(List<RecordedSideDataValue> sides, Predicate<UUID> eligible) {
        Set<UUID> seen = new HashSet<>();
        var represented = EnumSet.noneOf(ResultSide.class);
        for (var player : sides) {
            if (!eligible.test(player.profileId()) || player.side() == null) {
                throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
            }
            if (!seen.add(player.profileId())) {
                throw new BusinessException(ErrorCode.RESULT_PARTICIPANT_DUPLICATED);
            }
            represented.add(player.side());
        }
        if (!represented.contains(ResultSide.A) || !represented.contains(ResultSide.B)) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
        this.sides = List.copyOf(sides);
    }

    static ResultLineup fromFrozenRoster(List<MatchParticipantInfo> snapshot, List<UUID> sideA, List<UUID> sideB) {
        if (sideA == null || sideB == null || sideA.isEmpty() || sideB.isEmpty()) {
            throw new BusinessException(ErrorCode.RESULT_SIDES_INVALID);
        }
        Map<UUID, String> roster = new HashMap<>();
        for (var participant : snapshot) {
            roster.put(participant.profileId(), participant.fullName());
        }
        var sides = Stream.concat(sideA.stream().map(id -> new RecordedSideDataValue(id, ResultSide.A, roster.get(id))),
                sideB.stream().map(id -> new RecordedSideDataValue(id, ResultSide.B, roster.get(id)))).toList();
        return new ResultLineup(sides, roster::containsKey);
    }

    static ResultLineup imported(List<RecordedSideDataValue> sides) {
        return new ResultLineup(sides, id -> id != null);
    }

    List<RecordedSideDataValue> sides() {
        return sides;
    }
}
