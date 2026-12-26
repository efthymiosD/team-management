package com.decoupledx.teammanagement.webui;

import com.decoupledx.common.error.BusinessException;
import com.decoupledx.common.i18n.Countries;
import com.decoupledx.common.i18n.WebMessages;
import com.decoupledx.common.web.Uploads;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileApi;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PlayerProfileInfo;
import com.decoupledx.teammanagement.playerprofile.adapter.api.PreferredPosition;
import com.decoupledx.teammanagement.shared.ErrorCode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/// "My profile" page: the acting account's player profile
/// (provisioned on first visit — the profile-creation flow) and ONE form that
/// persists the WHOLE visible state on every submit — the full self-service
/// field set (name editable, phone required + validated, optional birthday,
/// nationality via the searchable country dropdown, the REQUIRED ordered
/// preferred-position multi-select) plus the OPTIONAL photo part. A
/// photo-only submit therefore never discards pending detail edits
/// (separate photo/detail forms lost unsaved changes).
/// The email is shown read-only. Consumes the player profile module API; the upload
/// bytes are validated + stored by the web layer first (ADR-0002).
@Controller
@RequiredArgsConstructor
class ProfilePageController {

    private static final String PHOTO_PREFIX = "photo-";

    private final PlayerProfileApi profileApi;
    private final WebMessages messages;
    private final Uploads uploads;
    private final Countries countries;

    @GetMapping("/players/me")
    String profile(Model model, RedirectAttributes redirect) {
        try {
            PlayerProfileInfo profile = profileApi.currentProfile();
            model.addAttribute("profile", profile);
            model.addAttribute("countries", countries);
            model.addAttribute("positionRoles", List.of(PreferredPosition.values()));
            model.addAttribute("positionLabels", positionLabels());
            if (profile.nationality() != null) {
                model.addAttribute("nationalityName",
                        countries.name(profile.nationality()));
            }
            if (profile.preferredPositions() != null
                    && !profile.preferredPositions().isEmpty()) {
                model.addAttribute("profilePositionLabels", joinedLabels(
                        profile.preferredPositions()));
            }
        } catch (BusinessException exception) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
            return "redirect:/";
        }
        return "profile";
    }

    @PostMapping("/players/me/profile")
    String updateProfile(@RequestParam String fullName, @RequestParam String phone,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate birthDate,
            @RequestParam(required = false) String nationality,
            @RequestParam(required = false) List<String> preferredPosition,
            @RequestParam(value = "photo", required = false) MultipartFile photo,
            RedirectAttributes redirect) {
        // The raw posted multi-values convert individually; an unknown role
        // or an EMPTY list is the position field's own error (inline hint)
        // and never reaches the domain.
        List<PreferredPosition> roles;
        boolean positionProblem = false;
        try {
            roles = postedPositions(preferredPosition);
        } catch (BusinessException conversionFailure) {
            return failedSave(redirect, fullName, phone, birthDate, nationality,
                    preferredPosition, true, null);
        }
        try {
            // never a half-applied profile.
            String photoPath = photo != null && !photo.isEmpty()
                    ? uploads.save(photo, ProfilePageController.PHOTO_PREFIX)
                    : null;
            profileApi.applyMyProfile(fullName, phone, birthDate, nationality, roles);
            if (photoPath != null) {
                profileApi.applyMyPhoto(photoPath);
            }
            redirect.addFlashAttribute("message", messages.get("profile.saved"));
        } catch (BusinessException exception) {
            // An empty/missing list IS the position field's error; the
            // backend's other field validations keep the general flash only.
            if (exception.errorCode() == ErrorCode.PROFILE_FIELD_INVALID
                    && (preferredPosition == null || preferredPosition.isEmpty())) {
                positionProblem = true;
            }
            return failedSave(redirect, fullName, phone, birthDate, nationality,
                    preferredPosition, positionProblem, exception);
        }
        return "redirect:/players/me";
    }

    private String failedSave(RedirectAttributes redirect, String fullName, String phone,
            LocalDate birthDate, String nationality, List<String> preferredPosition,
            boolean positionProblem, BusinessException exception) {
        if (exception != null) {
            redirect.addFlashAttribute("error", messages.errorMessage(exception));
        } else {
            redirect.addFlashAttribute("error", messages.get("profile.position.hint"));
        }
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        if (positionProblem) {
            fieldErrors.put(ProfileForm.FIELD_POSITION, messages.get("profile.position.hint"));
        }
        redirect.addFlashAttribute("profileForm", new ProfileForm(fullName, phone,
                birthDate == null ? null : birthDate.toString(), nationality,
                preferredPosition, fieldErrors));
        return "redirect:/players/me";
    }

    private List<PreferredPosition> postedPositions(List<String> preferredPosition) {
        if (preferredPosition == null) {
            return List.of();
        }
        List<PreferredPosition> roles = new ArrayList<>();
        for (String raw : preferredPosition) {
            roles.add(PreferredPosition.from(raw));
        }
        return roles;
    }

    private String joinedLabels(List<PreferredPosition> roles) {
        Map<String, String> labels = positionLabels();
        return roles.stream().map(role -> labels.get(role.name()))
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private Map<String, String> positionLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        for (PreferredPosition role : PreferredPosition.values()) {
            labels.put(role.name(),
                    messages.get("position." + role.name().toLowerCase()));
        }
        return labels;
    }
}
