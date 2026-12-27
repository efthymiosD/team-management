package com.decoupledx.teammanagement.playerprofile.domain;

import com.decoupledx.teammanagement.identity.adapter.api.AccountDirectoryApi;
import com.decoupledx.teammanagement.identity.adapter.api.AccountId;
import com.decoupledx.teammanagement.playerprofile.domain.port.PlayerProfileDataValue;
import com.decoupledx.teammanagement.playerprofile.domain.port.ProfileContactDataValue;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class ProfileContactsService {

    private final AccountDirectoryApi directory;

    ProfileContactDataValue enrich(PlayerProfileDataValue profile) {
        return profile == null ? null : enrichBatch(List.of(profile)).getFirst();
    }

    List<ProfileContactDataValue> enrichBatch(List<PlayerProfileDataValue> profiles) {
        List<AccountId> accountIds = profiles.stream()
                .map(PlayerProfileDataValue::accountId)
                .filter(Objects::nonNull)
                .distinct()
                .map(id -> AccountId.of(id.toString()))
                .toList();
        Map<UUID, String> emails = accountIds.isEmpty() ? Map.of() : directory.emails(accountIds);
        return profiles.stream().map(profile -> new ProfileContactDataValue(profile,
                profile.accountId() == null ? null : emails.get(profile.accountId()))).toList();
    }
}
