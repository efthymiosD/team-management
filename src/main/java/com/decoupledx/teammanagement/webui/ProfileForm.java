package com.decoupledx.teammanagement.webui;

import java.util.List;
import java.util.Map;

/**
 * The profile page's submitted-but-rejected form draft (ADR-0003: records in
 * their own files). On a failed submit it rides the redirect as a flash
 * attribute so EVERY typed value survives the error round-trip (general
 * rule: player input is always preserved). String fields render straight
 * back into the form inputs; per-field hints render under their inputs.
 */
record ProfileForm(String fullName, String phone, String birthDate, String nationality,
        List<String> preferredPositions, Map<String, String> fieldErrors) {

    static final String FIELD_POSITION = "preferredPosition";
}
