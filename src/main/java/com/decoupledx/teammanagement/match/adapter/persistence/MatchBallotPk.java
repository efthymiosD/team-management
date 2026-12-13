package com.decoupledx.teammanagement.match.adapter.persistence;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/** Composite primary key (match_id, profile_id) of {@link MatchBallotEntity}. */
@NoArgsConstructor(access = AccessLevel.PUBLIC)
public class MatchBallotPk implements Serializable {

    UUID matchId;
    UUID profileId;

    public MatchBallotPk(UUID matchId, UUID profileId) {
        this.matchId = matchId;
        this.profileId = profileId;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof MatchBallotPk pk
                && Objects.equals(matchId, pk.matchId)
                && Objects.equals(profileId, pk.profileId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(matchId, profileId);
    }
}
