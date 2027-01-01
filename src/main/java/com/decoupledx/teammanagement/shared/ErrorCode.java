package com.decoupledx.teammanagement.shared;


public enum ErrorCode implements com.decoupledx.common.error.ErrorCode {

    UNEXPECTED_ERROR(500, "An unexpected error occurred"),
    TEAM_NOT_FOUND(404, "Team not found"),
    PROFILE_NOT_FOUND(404, "Player profile not found"),
    MEMBER_NOT_FOUND(404, "Member not found in this team"),
    PROFILE_FIELD_INVALID(400, "A profile field value is invalid"),
    MEMBER_PENDING(409, "A pending member must claim their profile before being promoted"),
    TEAM_NAME_TAKEN(409, "A team with this name already exists"),
    ALREADY_MEMBER(409, "Player is already a member of this team"),
    NOT_TEAM_ADMIN(403, "Only team administrators may perform this action"),
    NOT_TEAM_MEMBER(403, "You are not a member of this team"),
    LAST_ADMIN(409, "Cannot remove or demote the last administrator of a team"),
    MEMBER_REMOVAL_BLOCKED(409,
            "The member cannot be removed while the team still has an unresolved match"),
    INVALID_UPLOAD_IMAGE_TYPE(415, "Only JPEG, PNG or WebP images may be uploaded"),
    UPLOAD_IMAGE_TOO_LARGE(413, "Images may be at most 5 MB"),
    UPLOAD_STORE_FAILED(500, "The upload could not be stored"),
    CLAIM_TOKEN_UNKNOWN(404, "The claim link is unknown or has already been used"),
    PROFILE_ALREADY_CLAIMED(409, "Player profile has already been claimed"),
    ACCOUNT_ALREADY_PROFILED(409, "This account already has a player profile"),
    INVITE_UNKNOWN(404, "This invite link is no longer valid"),
    INVITE_ALREADY_USED(409, "This invite link has already been used"),
    MATCH_NOT_FOUND(404, "Match not found"),
    MATCH_KICKOFF_IN_PAST(400, "A kick-off in the past cannot be scheduled"),
    VALIDATION_FAILED(400, "The submitted values are invalid"),
    MATCH_KICK_OFF_NOT_ON_GRID(400, "Kick-off must be on the whole or half hour"),
    MATCH_KICK_OFF_OUTSIDE_OPENING(400, "Kick-off must be within the venue opening times"),
    VOTING_CLOSED(409, "Voting has closed for this match"),
    BALLOT_ALREADY_RECORDED(409, "You have already voted in this match"),
    NO_BALLOT_RECORDED(409, "You have not voted in this match"),
    MATCH_IMMUTABLE(409, "A cancelled or completed match can no longer be changed"),
    MATCH_ALREADY_CONFIRMED(409, "This match is already confirmed"),
    MATCH_CONFIRM_REQUIRES_SOFT_LOCK(409,
            "Confirming before the ballot close requires a soft-locked ballot"),
    MATCH_SIZE_NOT_A_PRESET(409, "The resulting roster size must equal one active preset"),
    MATCH_FILL_IN_INVALID(409, "The fill-in members are invalid"),
    MATCH_NOT_CONFIRMED(409, "Only a confirmed match can record a result"),
    MATCH_REPLACE_INVALID(409, "The roster replacement is invalid"),
    MATCH_KICKED_OFF(409, "The match has kicked off — the roster is final"),
    MATCH_NOT_ENDED(409, "The match has not reached its scheduled end"),
    RESULT_NOT_FOUND(404, "Match result not found"),
    RESULT_ALREADY_RECORDED(409, "A result is already recorded for this match"),
    RESULT_PARTICIPANT_DUPLICATED(400, "A participant appears more than once in the sides"),
    RESULT_SIDES_INVALID(400, "The recorded sides are invalid"),
    RESULT_EDIT_CONFLICT(409, "The result was modified in the meantime — reload and retry"),
    RATINGS_NOT_CURRENT(409, "Player ratings are being refreshed — retry shortly"),
    IMPORT_BATCH_TOO_LARGE(400, "The import batch exceeds the configured size limits"),
    IMPORT_NAME_CONFLICT(409, "The import conflicts with a player name"),
    IMPORT_TOURNAMENT_UNSUPPORTED(400, "Tournament games cannot be imported here"),
    IMPORT_GAME_DUPLICATE(409, "A completed game in this batch was already imported"),
    IMPORT_PHONE_CONFLICT(409,
            "Some phones in this batch already belong to existing players — review and confirm"),
    IMPORT_KICKOFF_CONFLICT(409,
            "Some games in this batch have kick-off times that were already imported — review and confirm"),
    IMPORT_IN_PROGRESS(409, "Another import is running for this team — try again shortly"),
    IMPORT_FAILED(500, "The import could not be completed"),
    PHONE_FIELD_INVALID(400,
            "The phone number is invalid — include the country code, e.g. +306945550001"),
    PHONE_TAKEN(409, "A player profile with this phone number already exists"),
    PROPOSAL_NOT_FOUND(404, "Assignment proposal not found"),
    PROPOSALS_DISABLED(409, "Assignment proposals are disabled"),
    PROPOSAL_WINDOW_CLOSED(409, "A recorded result closed proposal changes for this match"),
    PROPOSAL_FINALIZATION_RETIRED(409, "Assignment proposals do not need finalization"),
    PROPOSAL_INPUTS_UNAVAILABLE(409, "No inputs are available for this proposal"),
    PROPOSAL_ALREADY_FINALIZED(409, "The proposal is already finalized"),
    PROPOSAL_EDIT_CONFLICT(409, "The proposal was modified in the meantime — reload and retry"),
    PROPOSAL_SWAP_INVALID(400, "Select two different participants in different assignments"),
    SEASON_ALREADY_ENDED(409, "The season has already ended"),
    SEASON_NOT_FOUND(404, "Season not found in this team");

    private final int httpStatus;
    private final String defaultMessage;

    ErrorCode(int httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }
}
