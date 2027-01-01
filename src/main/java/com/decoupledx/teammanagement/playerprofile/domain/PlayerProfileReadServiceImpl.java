package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileReadService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.ProfileContactDataValue;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerProfileReadServiceImpl implements PlayerProfileReadService {

    private final CurrentPlayerProfile currentPlayer;
    private final PlayerProfileRepository profiles;
    private final ProfileContactsService contacts;

    @Override
    public ProfileContactDataValue currentProfile() {
        return contacts.enrich(currentPlayer.current());
    }

    @Override
    public UUID currentProfileId() {
        return currentPlayer.current().id();
    }

    @Override
    public UUID profileIdForAccount(UUID accountId) {
        PlayerProfileDataValue profile = profiles.findByAccount(accountId);
        return profile == null ? null : profile.id();
    }

    @Override
    public ProfileContactDataValue profile(UUID profileId) {
        return contacts.enrich(profiles.find(profileId));
    }

    @Override
    public List<ProfileContactDataValue> profilesByIds(Collection<UUID> profileIds) {
        return profileIds.isEmpty() ? List.of() : contacts.enrichBatch(profiles.findAllByIds(profileIds));
    }

    @Override
    public List<ProfileContactDataValue> profilesByPhones(Collection<String> phones) {
        return phones.isEmpty() ? List.of()
                : contacts.enrichBatch(profiles.findByPhones(phones));
    }

    @Override
    public boolean isPending(UUID profileId) {
        PlayerProfileDataValue profile = profiles.find(profileId);
        return profile != null && profile.accountId() == null;
    }
}
