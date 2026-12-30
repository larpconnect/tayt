package org.larpconnect.tayt.api.studio;

import com.google.common.base.Strings;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Pure Logic Operation validating {@code POST /api/v1/studioInvites}, {@code GET
 * /api/v1/studioInvites}, {@code POST /api/v1/studioInvites:inspect}, and {@code POST
 * /api/v1/studioInvites/{studioInvite}:revoke} inputs, exposing continuation-passing routers so
 * {@link StudioInviteController} remains a logic-free Integration (CC = 1).
 */
final class StudioInviteInputValidator {
  private static final String INVALID_RESTRICTED_EMAIL_DETAIL =
      "restrictedEmail must be a valid email address (at most 254 characters).";
  private static final String INVALID_LABEL_DETAIL =
      "label must be at most 255 characters without control characters.";
  private static final String INVALID_PAGE_SIZE_DETAIL = "pageSize must be between 1 and 100.";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "pageToken is malformed or unsupported.";
  private static final String INVALID_INVITE_ID_DETAIL =
      "studioInvite path parameter must be a canonical lowercase RFC 9562 UUIDv7.";
  private static final String INVALID_INSPECT_TOKEN_DETAIL =
      "inviteToken must be a non-blank string (1..128 characters) without control characters.";

  private StudioInviteInputValidator() {}

  static StudioInviteInputValidator create() {
    return new StudioInviteInputValidator();
  }

  <T> T routeCreate(
      CreateStudioInviteRequest body,
      Function<CreateStudioInviteCommand, T> onValid,
      Function<String, T> onInvalid) {
    return switch (parseCreateCommand(body)) {
      case ValidationOutcome.Valid<CreateStudioInviteCommand>(var command) ->
          onValid.apply(command);
      case ValidationOutcome.Invalid<CreateStudioInviteCommand>(var detail) ->
          onInvalid.apply(detail);
    };
  }

  <T> T routePageRequest(
      @Nullable Integer rawPageSize,
      @Nullable String rawPageToken,
      Function<StudioInvitePageRequest, T> onValid,
      Function<String, T> onInvalid) {
    return switch (parsePageRequest(rawPageSize, rawPageToken)) {
      case ValidationOutcome.Valid<StudioInvitePageRequest>(var pageRequest) ->
          onValid.apply(pageRequest);
      case ValidationOutcome.Invalid<StudioInvitePageRequest>(var detail) ->
          onInvalid.apply(detail);
    };
  }

  <T> T routeInviteId(
      String rawStudioInvite, Function<StudioInviteId, T> onValid, Function<String, T> onInvalid) {
    if (!StudioValidationSupport.isCanonicalUuidV7(rawStudioInvite)) {
      return onInvalid.apply(INVALID_INVITE_ID_DETAIL);
    }
    return onValid.apply(StudioInviteId.parse(rawStudioInvite));
  }

  <T> T routeInspect(
      InspectStudioInviteRequest body,
      Function<InspectStudioInviteCommand, T> onValid,
      Function<String, T> onInvalid) {
    var rawToken = body.inviteToken();
    if (rawToken == null || !StudioValidationSupport.isValidInspectInviteToken(rawToken)) {
      return onInvalid.apply(INVALID_INSPECT_TOKEN_DETAIL);
    }
    return onValid.apply(new InspectStudioInviteCommand(rawToken));
  }

  private static ValidationOutcome<CreateStudioInviteCommand> parseCreateCommand(
      CreateStudioInviteRequest body) {
    return switch (validateRestrictedEmail(body.restrictedEmail())) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var restrictedEmail) ->
          validateLabelAndAssemble(restrictedEmail, body.label());
    };
  }

  private static ValidationOutcome<CreateStudioInviteCommand> validateLabelAndAssemble(
      Optional<String> restrictedEmail, @Nullable String rawLabel) {
    return switch (validateLabel(rawLabel)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var label) ->
          new ValidationOutcome.Valid<>(new CreateStudioInviteCommand(restrictedEmail, label));
    };
  }

  private static ValidationOutcome<Optional<String>> validateRestrictedEmail(
      @Nullable String rawRestrictedEmail) {
    if (rawRestrictedEmail == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    if (rawRestrictedEmail.length() > BasicEmails.MAX_LENGTH
        || ControlCharacters.containsControlChar(rawRestrictedEmail)) {
      return new ValidationOutcome.Invalid<>(INVALID_RESTRICTED_EMAIL_DETAIL);
    }
    if (rawRestrictedEmail.isBlank()) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    var normalized = BasicEmails.normalize(rawRestrictedEmail);
    if (!BasicEmails.isValid(normalized)) {
      return new ValidationOutcome.Invalid<>(INVALID_RESTRICTED_EMAIL_DETAIL);
    }
    return new ValidationOutcome.Valid<>(Optional.of(normalized));
  }

  private static ValidationOutcome<Optional<String>> validateLabel(@Nullable String rawLabel) {
    if (rawLabel == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    if (rawLabel.length() > StudioValidationSupport.MAX_INVITE_LABEL_LENGTH
        || ControlCharacters.containsControlChar(rawLabel)) {
      return new ValidationOutcome.Invalid<>(INVALID_LABEL_DETAIL);
    }
    var trimmed = rawLabel.strip();
    if (trimmed.isEmpty()) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    return new ValidationOutcome.Valid<>(Optional.of(trimmed));
  }

  private static ValidationOutcome<StudioInvitePageRequest> parsePageRequest(
      @Nullable Integer rawPageSize, @Nullable String rawPageToken) {
    var effectivePageSize =
        rawPageSize == null ? StudioInvitePageRequest.DEFAULT_PAGE_SIZE : rawPageSize;
    if (effectivePageSize < 1 || effectivePageSize > StudioInvitePageRequest.MAX_PAGE_SIZE) {
      return new ValidationOutcome.Invalid<>(INVALID_PAGE_SIZE_DETAIL);
    }
    if (Strings.isNullOrEmpty(rawPageToken)) {
      return new ValidationOutcome.Valid<>(
          new StudioInvitePageRequest(effectivePageSize, Optional.empty()));
    }
    if (!StudioValidationSupport.isValidOpaquePageToken(rawPageToken)) {
      return new ValidationOutcome.Invalid<>(INVALID_PAGE_TOKEN_DETAIL);
    }
    return new ValidationOutcome.Valid<>(
        new StudioInvitePageRequest(effectivePageSize, Optional.of(rawPageToken)));
  }

  private sealed interface ValidationOutcome<V>
      permits ValidationOutcome.Valid, ValidationOutcome.Invalid {
    record Valid<V>(V value) implements ValidationOutcome<V> {}

    record Invalid<V>(String detail) implements ValidationOutcome<V> {}
  }
}
