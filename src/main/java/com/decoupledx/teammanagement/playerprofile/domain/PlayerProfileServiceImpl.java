package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileService;
import com.decoupledx.teammanagement.playerprofile.domain.port.ProfileContactDataValue;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerProfileServiceImpl implements PlayerProfileService {

    private final CurrentPlayerProfile currentPlayer;
    private final PlayerProfileRepository profiles;
    private final Clock clock;
    private final ProfileContactsService contacts;

    @Override
    public boolean myProfileIsComplete() {
        return PlayerProfile.from(currentPlayer.current()).isComplete();
    }

    @Override
    public ProfileContactDataValue applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions) {
        PlayerProfileDataValue profile = currentPlayer.current();
        PlayerProfile changed = PlayerProfile.from(profile);
        changed.updateDetails(fullName, phone, birthDate, nationality, preferredPositions,
                clock.instant());
        return contacts.enrich(profiles.save(changed.toData()));
    }
}
