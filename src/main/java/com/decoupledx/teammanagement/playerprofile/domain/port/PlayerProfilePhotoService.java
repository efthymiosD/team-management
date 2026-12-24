package com.decoupledx.teammanagement.playerprofile.domain.port;


/**
 * The acting account manages ITS OWN player profile's media. "me" variant:
 * the profile is resolved inside (ADR-0002) and provisioned on first use.
 */
public interface PlayerProfilePhotoService {

    PlayerProfileDataValue applyMyPhoto(String photoPath);
}
