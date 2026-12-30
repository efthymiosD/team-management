package com.decoupledx.teammanagement.match.domain;

import com.decoupledx.teammanagement.match.domain.port.MatchParticipantDataValue;
import com.decoupledx.teammanagement.match.domain.port.MatchRosterEntryDataValue;
import java.util.ArrayList;
import java.util.List;

/// The captured close-roster: the vote-time-ordered voters with the
/// squad/queue split — the first N entries are the SQUAD (N = the confirmed
/// preset, the largest met), the rest the waiting QUEUE; with no preset met
/// every voter is SQUAD. Fill-in guests are appended as GUEST entries by the
/// confirmation flow itself.
final class MatchCloseRosters {

    private final List<MatchParticipantDataValue> liveRoster;
    private final Integer confirmedSize;

    MatchCloseRosters(List<MatchParticipantDataValue> liveRoster, Integer confirmedSize) {
        this.liveRoster = liveRoster;
        this.confirmedSize = confirmedSize;
    }

    List<MatchRosterEntryDataValue> roster() {
        List<MatchRosterEntryDataValue> entries = new ArrayList<>();
        int squadSize = confirmedSize == null ? liveRoster.size() : confirmedSize;
        for (int index = 0; index < liveRoster.size(); index++) {
            var voter = liveRoster.get(index);
            String role = index < squadSize ? MatchRosterRole.SQUAD.name() : MatchRosterRole.QUEUE.name();
            entries.add(new MatchRosterEntryDataValue(voter.profileId(), voter.fullName(),
                    voter.votedAt(), role));
        }
        return List.copyOf(entries);
    }
}
