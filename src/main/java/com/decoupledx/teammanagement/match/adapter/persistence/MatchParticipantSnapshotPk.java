package com.decoupledx.teammanagement.match.adapter.persistence;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Composite primary key (match_id, profile_id) of {@link MatchParticipantSnapshotEntity}. */
@NoArgsConstructor(access = AccessLevel.PUBLIC)
public class MatchParticipantSnapshotPk implements Serializable {

    UUID matchId;
    UUID profileId;

    public MatchParticipantSnapshotPk(UUID matchId, UUID profileId) {
        this.matchId = matchId;
        this.profileId = profileId;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MatchParticipantSnapshotPk pk
                && Objects.equals(matchId, pk.matchId)
                && Objects.equals(profileId, pk.profileId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(matchId, profileId);
    }
}
