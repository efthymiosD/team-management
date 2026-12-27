package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.RatingCalculation;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingIdentityRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingPublicationDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayGameDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.RatingReplayService;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class RatingReplayServiceImpl implements RatingReplayService {

    private final RatingReplayRepository replay;
    private final RatingIdentityRepository identities;
    private final RatingCalculation calculation;

    @Override
    public long lockIdentityRevision() {
        return identities.lockRevision();
    }

    @Override
    public String modelVersion() {
        return calculation.replayModelVersion();
    }

    @Override
    public RatingPublicationDataValue lockPublication() {
        return replay.lockPublication();
    }

    @Override
    public void clearProjection() {
        replay.clearProjection();
    }

    @Override
    public Map<String, Long> replayPage(long revision, List<RatingReplayGameDataValue> games) {
        Set<UUID> sourceIds = new HashSet<>();
        games.forEach(game -> addParticipants(sourceIds, game));
        Map<UUID, UUID> aliases = identities.aliases(sourceIds);
        Map<String, String> exclusions = new HashMap<>();
        List<RatingReplayGameDataValue> eligible = games.stream()
                .map(game -> canonicalGame(game, aliases))
                .filter(game -> include(game, exclusions))
                .toList();
        Set<UUID> canonicalIds = new HashSet<>();
        eligible.forEach(game -> addParticipants(canonicalIds, game));
        new RatingReplayPageService(calculation, replay, revision, canonicalIds).apply(eligible);
        replay.saveExclusions(exclusions);
        return exclusions.values().stream().collect(Collectors.groupingBy(reason -> reason, Collectors.counting()));
    }

    @Override
    public void publish(RatingPublicationDataValue publication) {
        replay.publish(publication);
    }

    private static void addParticipants(Set<UUID> ids, RatingReplayGameDataValue game) {
        ids.addAll(game.sideA());
        ids.addAll(game.sideB());
    }

    private static RatingReplayGameDataValue canonicalGame(RatingReplayGameDataValue game, Map<UUID, UUID> aliases) {
        return game.withSides(canonicalSide(game.sideA(), aliases), canonicalSide(game.sideB(), aliases));
    }

    private static List<UUID> canonicalSide(List<UUID> side, Map<UUID, UUID> aliases) {
        return side.stream().map(id -> aliases.getOrDefault(id, id)).sorted().toList();
    }

    private static boolean include(RatingReplayGameDataValue game, Map<String, String> exclusions) {
        RatingExclusion reason = exclusion(game);
        if (reason == null) {
            return true;
        }
        exclusions.put(game.sourceKey(), reason.name());
        return false;
    }

    private static RatingExclusion exclusion(RatingReplayGameDataValue game) {
        if (!game.eligible()) {
            return RatingExclusion.INELIGIBLE;
        }
        long totalA = game.sideA().size() + game.guestsA();
        long totalB = game.sideB().size() + game.guestsB();
        if (totalA == 0 || totalB == 0) {
            return RatingExclusion.EMPTY_SIDE;
        }
        Set<UUID> ids = new HashSet<>();
        addParticipants(ids, game);
        if (ids.size() != (long) game.sideA().size() + game.sideB().size()) {
            return RatingExclusion.DUPLICATE_CANONICAL_PARTICIPANT;
        }
        return null;
    }
}
