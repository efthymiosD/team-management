package com.decoupledx.teammanagement.playerprofile.domain;
import com.decoupledx.teammanagement.playerprofile.domain.port.CurrentPlayerProfile;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfilePhotoService;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileRepository;
import com.decoupledx.teammanagement.playerprofile.domain.port.ProfileContactDataValue;
import java.time.Clock;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class PlayerProfilePhotoServiceImpl implements PlayerProfilePhotoService {

    private final CurrentPlayerProfile currentPlayer;
    private final PlayerProfileRepository profiles;
    private final Clock clock;
    private final ProfileContactsService contacts;

    @Override
    public ProfileContactDataValue applyMyPhoto(String photoPath) {
        // reaps the directory — never delete on the request path
        PlayerProfileDataValue profile = currentPlayer.current();
        PlayerProfile changed = PlayerProfile.from(profile);
        changed.applyPhoto(photoPath, clock.instant());
        return contacts.enrich(profiles.save(changed.toData()));
    }
}
