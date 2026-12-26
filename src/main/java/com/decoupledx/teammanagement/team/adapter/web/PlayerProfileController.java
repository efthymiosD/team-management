package com.decoupledx.teammanagement.team.adapter.web;

import com.decoupledx.common.web.Uploads;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.team.adapter.api.TeamApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * "me"-scoped profile flows: photo upload (the acting account's own profile)
 * and claim redemption (the invite token binds the acting account to the
 * unclaimed player profile). Pure delegation (ADR-0002: no threading of the
 * account by adapters; the upload validates + stores first, the domain only
 * ever sees the web path).
 */
@RestController
@RequiredArgsConstructor
class PlayerProfileController {

    private static final String PHOTO_PREFIX = "photo-";

    private final TeamApi teams;
    private final PlayerProfileApi players;
    private final Uploads uploads;

    @PostMapping("/api/players/me/photo")
    PlayerProfileInfo uploadMyPhoto(@RequestParam("photo") MultipartFile photo) {
        return players.applyMyPhoto(uploads.save(photo, PHOTO_PREFIX));
    }

    @PostMapping("/api/claims")
    PlayerProfileInfo claim(@Valid @RequestBody ProfileClaimRequest request) {
        return teams.claim(request.claimToken());
    }
}
