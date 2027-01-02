package org.larpconnect.tayt.api.studio;

import com.google.common.base.Strings;
import java.net.URI;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/**
 * Pure Logic Operation validating {@code /api/v1/studioRequests*} inputs and exposing
 * continuation-passing routers so {@link StudioRequestController} remains a logic-free Integration
 * (CC = 1).
 */
final class StudioRequestInputValidator {
  private static final String INVALID_DISPLAY_NAME_DETAIL =
      "displayName must be non-blank (1..120 characters) without control characters.";
  private static final String INVALID_ALIAS_DETAIL =
      "alias must be 3..63 lowercase kebab-case characters starting with [a-z], excluding reserved"
          + " route tokens and UUID shapes.";
  private static final String INVALID_DESCRIPTION_DETAIL =
      "description must be at most 2000 characters without disallowed control characters.";
  private static final String INVALID_REQUEST_NOTE_DETAIL =
      "requestNote must be at most 1000 characters without disallowed control characters.";
  private static final String INVALID_SHARED_REASON_DETAIL =
      "sharedReason must be at most 500 characters without disallowed control characters.";
  private static final String INVALID_PRIVATE_REASON_DETAIL =
      "privateReason must be at most 1000 characters without disallowed control characters.";
  private static final String INVALID_STATE_DETAIL =
      "state must be one of PENDING, APPROVED, REJECTED, or CANCELLED.";
  private static final String INVALID_PAGE_SIZE_DETAIL = "pageSize must be between 1 and 100.";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "pageToken is malformed or unsupported.";
  private static final String INVALID_REQUEST_ID_DETAIL =
      "studioRequest path parameter must be a canonical lowercase RFC 9562 UUIDv7.";

  private StudioRequestInputValidator() {}

  static StudioRequestInputValidator create() {
    return new StudioRequestInputValidator();
  }

  <T> T routeCreate(
      CreateStudioRequestPayload body,
      Function<CreateStudioRequestCommand, T> onValid,
      Function<String, T> onInvalid) {
    return switch (parseCreateCommand(body)) {
      case ValidationOutcome.Valid<CreateStudioRequestCommand>(var command) ->
          onValid.apply(command);
      case ValidationOutcome.Invalid<CreateStudioRequestCommand>(var detail) ->
          onInvalid.apply(detail);
    };
  }

  <T> T routePageRequest(
      @Nullable Boolean rawMine,
      @Nullable String rawState,
      @Nullable Integer rawPageSize,
      @Nullable String rawPageToken,
      Function<StudioRequestPageRequest, T> onValid,
      Function<String, T> onInvalid) {
    return switch (parsePageRequest(rawMine, rawState, rawPageSize, rawPageToken)) {
      case ValidationOutcome.Valid<StudioRequestPageRequest>(var pageRequest) ->
          onValid.apply(pageRequest);
      case ValidationOutcome.Invalid<StudioRequestPageRequest>(var detail) ->
          onInvalid.apply(detail);
    };
  }

  <T> T routeRequestId(
      String rawStudioRequest,
      Function<StudioRequestId, T> onValid,
      Function<String, T> onInvalid) {
    if (!StudioValidationSupport.isCanonicalUuidV7(rawStudioRequest)) {
      return onInvalid.apply(INVALID_REQUEST_ID_DETAIL);
    }
    return onValid.apply(StudioRequestId.parse(rawStudioRequest));
  }

  <T> T routeReject(
      String rawStudioRequest,
      @Nullable RejectStudioRequestPayload body,
      BiFunction<StudioRequestId, RejectStudioRequestCommand, T> onValid,
      BiFunction<String, URI, T> onInvalid) {
    if (!StudioValidationSupport.isCanonicalUuidV7(rawStudioRequest)) {
      return onInvalid.apply(
          INVALID_REQUEST_ID_DETAIL, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE);
    }
    var studioRequestId = StudioRequestId.parse(rawStudioRequest);
    if (body == null) {
      return onValid.apply(
          studioRequestId, new RejectStudioRequestCommand(Optional.empty(), Optional.empty()));
    }
    return switch (parseRejectCommand(body)) {
      case ValidationOutcome.Valid<RejectStudioRequestCommand>(var command) ->
          onValid.apply(studioRequestId, command);
      case ValidationOutcome.Invalid<RejectStudioRequestCommand>(var detail) ->
          onInvalid.apply(detail, StudioValidationSupport.rejectRequestInstance(studioRequestId));
    };
  }

  private static ValidationOutcome<CreateStudioRequestCommand> parseCreateCommand(
      CreateStudioRequestPayload body) {
    return switch (validateDisplayName(body.displayName())) {
      case ValidationOutcome.Invalid<String>(var detail) -> new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<String>(var displayName) ->
          validateAliasAndOptionalFields(displayName, body);
    };
  }

  private static ValidationOutcome<CreateStudioRequestCommand> validateAliasAndOptionalFields(
      String displayName, CreateStudioRequestPayload body) {
    return switch (validateAlias(body.alias())) {
      case ValidationOutcome.Invalid<StudioAlias>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<StudioAlias>(var alias) ->
          validateDescriptionAndNote(displayName, alias, body.description(), body.requestNote());
    };
  }

  private static ValidationOutcome<CreateStudioRequestCommand> validateDescriptionAndNote(
      String displayName,
      StudioAlias alias,
      @Nullable String rawDescription,
      @Nullable String rawRequestNote) {
    return switch (validateOptionalMultiline(
        rawDescription,
        StudioValidationSupport.MAX_DESCRIPTION_LENGTH,
        INVALID_DESCRIPTION_DETAIL)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var description) ->
          validateNoteAndAssemble(displayName, alias, description, rawRequestNote);
    };
  }

  private static ValidationOutcome<CreateStudioRequestCommand> validateNoteAndAssemble(
      String displayName,
      StudioAlias alias,
      Optional<String> description,
      @Nullable String rawRequestNote) {
    return switch (validateOptionalMultiline(
        rawRequestNote,
        StudioValidationSupport.MAX_REQUEST_NOTE_LENGTH,
        INVALID_REQUEST_NOTE_DETAIL)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var requestNote) ->
          new ValidationOutcome.Valid<>(
              new CreateStudioRequestCommand(displayName, alias, description, requestNote));
    };
  }

  private static ValidationOutcome<RejectStudioRequestCommand> parseRejectCommand(
      RejectStudioRequestPayload body) {
    return switch (validateOptionalMultiline(
        body.sharedReason(),
        StudioValidationSupport.MAX_SHARED_REJECTION_REASON_LENGTH,
        INVALID_SHARED_REASON_DETAIL)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var sharedReason) ->
          validatePrivateReasonAndAssemble(sharedReason, body.privateReason());
    };
  }

  private static ValidationOutcome<RejectStudioRequestCommand> validatePrivateReasonAndAssemble(
      Optional<String> sharedReason, @Nullable String rawPrivateReason) {
    return switch (validateOptionalMultiline(
        rawPrivateReason,
        StudioValidationSupport.MAX_PRIVATE_REJECTION_REASON_LENGTH,
        INVALID_PRIVATE_REASON_DETAIL)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var privateReason) ->
          new ValidationOutcome.Valid<>(
              new RejectStudioRequestCommand(sharedReason, privateReason));
    };
  }

  private static ValidationOutcome<String> validateDisplayName(@Nullable String rawDisplayName) {
    if (rawDisplayName == null || ControlCharacters.containsControlChar(rawDisplayName)) {
      return new ValidationOutcome.Invalid<>(INVALID_DISPLAY_NAME_DETAIL);
    }
    var trimmed = rawDisplayName.strip();
    if (trimmed.isEmpty() || trimmed.length() > StudioValidationSupport.MAX_DISPLAY_NAME_LENGTH) {
      return new ValidationOutcome.Invalid<>(INVALID_DISPLAY_NAME_DETAIL);
    }
    return new ValidationOutcome.Valid<>(trimmed);
  }

  private static ValidationOutcome<StudioAlias> validateAlias(@Nullable String rawAlias) {
    if (rawAlias == null) {
      return new ValidationOutcome.Invalid<>(INVALID_ALIAS_DETAIL);
    }
    var parsed = StudioAlias.tryParse(rawAlias);
    if (parsed.isEmpty()) {
      return new ValidationOutcome.Invalid<>(INVALID_ALIAS_DETAIL);
    }
    return new ValidationOutcome.Valid<>(parsed.orElseThrow());
  }

  private static ValidationOutcome<Optional<String>> validateOptionalMultiline(
      @Nullable String rawValue, int maxLength, String invalidDetail) {
    if (rawValue == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    try {
      return new ValidationOutcome.Valid<>(MultilineText.normalizeOptional(rawValue, maxLength));
    } catch (IllegalArgumentException ex) {
      return new ValidationOutcome.Invalid<>(invalidDetail);
    }
  }

  private static ValidationOutcome<StudioRequestPageRequest> parsePageRequest(
      @Nullable Boolean rawMine,
      @Nullable String rawState,
      @Nullable Integer rawPageSize,
      @Nullable String rawPageToken) {
    return switch (parseOptionalState(rawState)) {
      case ValidationOutcome.Invalid<Optional<StudioRequestState>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<StudioRequestState>>(var state) ->
          parsePaginationAndAssemble(
              Boolean.TRUE.equals(rawMine), state, rawPageSize, rawPageToken);
    };
  }

  private static ValidationOutcome<Optional<StudioRequestState>> parseOptionalState(
      @Nullable String rawState) {
    if (rawState == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    return switch (rawState) {
      case "PENDING" -> new ValidationOutcome.Valid<>(Optional.of(StudioRequestState.PENDING));
      case "APPROVED" -> new ValidationOutcome.Valid<>(Optional.of(StudioRequestState.APPROVED));
      case "REJECTED" -> new ValidationOutcome.Valid<>(Optional.of(StudioRequestState.REJECTED));
      case "CANCELLED" -> new ValidationOutcome.Valid<>(Optional.of(StudioRequestState.CANCELLED));
      default -> new ValidationOutcome.Invalid<>(INVALID_STATE_DETAIL);
    };
  }

  private static ValidationOutcome<StudioRequestPageRequest> parsePaginationAndAssemble(
      boolean mineOnly,
      Optional<StudioRequestState> state,
      @Nullable Integer rawPageSize,
      @Nullable String rawPageToken) {
    var effectivePageSize =
        rawPageSize == null ? StudioRequestPageRequest.DEFAULT_PAGE_SIZE : rawPageSize;
    if (effectivePageSize < 1 || effectivePageSize > StudioRequestPageRequest.MAX_PAGE_SIZE) {
      return new ValidationOutcome.Invalid<>(INVALID_PAGE_SIZE_DETAIL);
    }
    if (Strings.isNullOrEmpty(rawPageToken)) {
      return new ValidationOutcome.Valid<>(
          new StudioRequestPageRequest(mineOnly, state, effectivePageSize, Optional.empty()));
    }
    if (!StudioValidationSupport.isValidOpaquePageToken(rawPageToken)) {
      return new ValidationOutcome.Invalid<>(INVALID_PAGE_TOKEN_DETAIL);
    }
    return new ValidationOutcome.Valid<>(
        new StudioRequestPageRequest(
            mineOnly, state, effectivePageSize, Optional.of(rawPageToken)));
  }

  private sealed interface ValidationOutcome<V>
      permits ValidationOutcome.Valid, ValidationOutcome.Invalid {
    record Valid<V>(V value) implements ValidationOutcome<V> {}

    record Invalid<V>(String detail) implements ValidationOutcome<V> {}
  }
}
