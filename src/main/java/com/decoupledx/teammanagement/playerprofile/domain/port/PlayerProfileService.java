package com.decoupledx.teammanagement.playerprofile.domain.port;

import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import java.time.LocalDate;
import java.util.List;

/// The acting account manages ITS OWN player profile — the full self-service
/// field set (name, phone, birthday, nationality). "me" variant: the profile
/// is resolved inside (ADR-0002) and provisioned on first use. Phone is
/// required and validated (liberal international format); nationality is an
/// optional ISO 3166-1 alpha-2 code.
public interface PlayerProfileService {

    /// Whether the acting account's required info is saved (gate input).
    boolean myProfileIsComplete();

    ProfileContactDataValue applyMyProfile(String fullName, String phone, LocalDate birthDate,
            String nationality, List<PreferredPosition> preferredPositions);
}
