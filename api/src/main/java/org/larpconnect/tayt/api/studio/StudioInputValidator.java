package org.larpconnect.tayt.api.studio;

import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/**
 * Pure Logic Operation validating {@code POST /api/v1/studios} payloads, {@code GET
 * /api/v1/studios} pagination parameters, and {@code GET /api/v1/studios/{studio}} targets,
 * exposing continuation-passing routers so {@link StudioController} remains a logic-free
 * Integration (CC = 1).
 */
final class StudioInputValidator {
  private static final String INVALID_DISPLAY_NAME_DETAIL =
      "displayName must be non-blank (1..120 characters) without control characters.";
  private static final String INVALID_ALIAS_DETAIL =
      "alias must be 3..63 lowercase kebab-case characters starting with [a-z], excluding reserved"
          + " route tokens and UUID shapes.";
  private static final String INVALID_DESCRIPTION_DETAIL =
      "description must be at most 2000 characters without disallowed control characters.";
  private static final String INVALID_OWNER_EMAIL_DETAIL =
      "ownerEmail must be a valid email address (at most 254 characters).";
  private static final String INVALID_INVITE_TOKEN_DETAIL =
      "inviteToken must be a 43-character unpadded Base64URL Studio invite token.";
  private static final String COMBINED_OWNER_AND_INVITE_DETAIL =
      "ownerEmail and inviteToken must not both be specified.";
  private static final String INVALID_PAGE_SIZE_DETAIL = "pageSize must be between 1 and 100.";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "pageToken is malformed or unsupported.";
  private static final String INVALID_STUDIO_TARGET_DETAIL =
      "studio path parameter must be a valid RFC 9562 UUIDv4 public_id or non-UUID StudioAlias.";

  private StudioInputValidator() {}

  static StudioInputValidator create() {
    return new StudioInputValidator();
  }

  <T> T routeCreate(
      CreateStudioRequest body,
      Function<CreateStudioCommand, T> onValid,
      Function<String, T> onInvalid) {
    return switch (parseCreateCommand(body)) {
      case ValidationOutcome.Valid<CreateStudioCommand>(var command) -> onValid.apply(command);
      case ValidationOutcome.Invalid<CreateStudioCommand>(var detail) -> onInvalid.apply(detail);
    };
  }

  <T> T routePageRequest(
      @Nullable Boolean rawMine,
      @Nullable Integer rawPageSize,
      @Nullable String rawPageToken,
      Function<StudioPageRequest, T> onValid,
      Function<String, T> onInvalid) {
    return switch (parsePageRequest(rawMine, rawPageSize, rawPageToken)) {
      case ValidationOutcome.Valid<StudioPageRequest>(var pageRequest) ->
          onValid.apply(pageRequest);
      case ValidationOutcome.Invalid<StudioPageRequest>(var detail) -> onInvalid.apply(detail);
    };
  }

  <T> T routeTarget(
      String rawStudio, Function<StudioResourceTarget, T> onValid, Function<String, T> onInvalid) {
    var target = parseTarget(rawStudio);
    if (target.isEmpty()) {
      return onInvalid.apply(INVALID_STUDIO_TARGET_DETAIL);
    }
    return onValid.apply(target.orElseThrow());
  }

  static Optional<StudioResourceTarget> parseTarget(String rawStudio) {
    if (StudioValidationSupport.isCanonicalUuidV4(rawStudio)) {
      return Optional.of(new StudioResourceTarget.ByPublicId(PublicStudioId.parse(rawStudio)));
    }
    return StudioAlias.tryParse(rawStudio).map(StudioResourceTarget.ByAlias::new);
  }

  private static ValidationOutcome<CreateStudioCommand> parseCreateCommand(
      CreateStudioRequest body) {
    return switch (validateDisplayName(body.displayName())) {
      case ValidationOutcome.Invalid<String>(var detail) -> new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<String>(var displayName) ->
          validateAliasAndOptionalFields(displayName, body);
    };
  }

  private static ValidationOutcome<CreateStudioCommand> validateAliasAndOptionalFields(
      String displayName, CreateStudioRequest body) {
    return switch (validateAlias(body.alias())) {
      case ValidationOutcome.Invalid<StudioAlias>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<StudioAlias>(var alias) ->
          validateDescriptionAndDelegation(displayName, alias, body);
    };
  }

  private static ValidationOutcome<CreateStudioCommand> validateDescriptionAndDelegation(
      String displayName, StudioAlias alias, CreateStudioRequest body) {
    return switch (validateDescription(body.description())) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var description) ->
          validateOwnerEmailAndInviteToken(
              displayName, alias, description, body.ownerEmail(), body.inviteToken());
    };
  }

  private static ValidationOutcome<CreateStudioCommand> validateOwnerEmailAndInviteToken(
      String displayName,
      StudioAlias alias,
      Optional<String> description,
      @Nullable String rawOwnerEmail,
      @Nullable String rawInviteToken) {
    return switch (validateOwnerEmail(rawOwnerEmail)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var ownerEmail) ->
          validateInviteTokenAndAssemble(
              displayName, alias, description, ownerEmail, rawInviteToken);
    };
  }

  private static ValidationOutcome<CreateStudioCommand> validateInviteTokenAndAssemble(
      String displayName,
      StudioAlias alias,
      Optional<String> description,
      Optional<String> ownerEmail,
      @Nullable String rawInviteToken) {
    return switch (validateInviteToken(rawInviteToken)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var inviteToken) -> {
        if (ownerEmail.isPresent() && inviteToken.isPresent()) {
          yield new ValidationOutcome.Invalid<>(COMBINED_OWNER_AND_INVITE_DETAIL);
        }
        yield new ValidationOutcome.Valid<>(
            new CreateStudioCommand(displayName, alias, description, ownerEmail, inviteToken));
      }
    };
  }

  private static ValidationOutcome<String> validateDisplayName(@Nullable String rawDisplayName) {
    if (rawDisplayName == null
        || rawDisplayName.length() > StudioValidationSupport.MAX_DISPLAY_NAME_LENGTH
        || ControlCharacters.containsControlChar(rawDisplayName)) {
      return new ValidationOutcome.Invalid<>(INVALID_DISPLAY_NAME_DETAIL);
    }
    var trimmed = rawDisplayName.strip();
    if (trimmed.isEmpty()) {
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

  private static ValidationOutcome<Optional<String>> validateDescription(
      @Nullable String rawDescription) {
    if (rawDescription == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    if (rawDescription.length() > StudioValidationSupport.MAX_DESCRIPTION_LENGTH) {
      return new ValidationOutcome.Invalid<>(INVALID_DESCRIPTION_DETAIL);
    }
    try {
      return new ValidationOutcome.Valid<>(
          MultilineText.normalizeOptional(
              rawDescription, StudioValidationSupport.MAX_DESCRIPTION_LENGTH));
    } catch (IllegalArgumentException ex) {
      return new ValidationOutcome.Invalid<>(INVALID_DESCRIPTION_DETAIL);
    }
  }

  private static ValidationOutcome<Optional<String>> validateOwnerEmail(
      @Nullable String rawOwnerEmail) {
    if (rawOwnerEmail == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    if (rawOwnerEmail.length() > BasicEmails.MAX_LENGTH
        || ControlCharacters.containsControlChar(rawOwnerEmail)) {
      return new ValidationOutcome.Invalid<>(INVALID_OWNER_EMAIL_DETAIL);
    }
    var normalized = BasicEmails.normalize(rawOwnerEmail);
    if (!BasicEmails.isValid(normalized)) {
      return new ValidationOutcome.Invalid<>(INVALID_OWNER_EMAIL_DETAIL);
    }
    return new ValidationOutcome.Valid<>(Optional.of(normalized));
  }

  private static ValidationOutcome<Optional<String>> validateInviteToken(
      @Nullable String rawInviteToken) {
    if (rawInviteToken == null) {
      return new ValidationOutcome.Valid<>(Optional.empty());
    }
    if (!StudioValidationSupport.isCanonicalRawInviteToken(rawInviteToken)) {
      return new ValidationOutcome.Invalid<>(INVALID_INVITE_TOKEN_DETAIL);
    }
    return new ValidationOutcome.Valid<>(Optional.of(rawInviteToken));
  }

  private static ValidationOutcome<StudioPageRequest> parsePageRequest(
      @Nullable Boolean rawMine, @Nullable Integer rawPageSize, @Nullable String rawPageToken) {
    var effectivePageSize = rawPageSize == null ? StudioPageRequest.DEFAULT_PAGE_SIZE : rawPageSize;
    if (effectivePageSize < 1 || effectivePageSize > StudioPageRequest.MAX_PAGE_SIZE) {
      return new ValidationOutcome.Invalid<>(INVALID_PAGE_SIZE_DETAIL);
    }
    var mineOnly = Boolean.TRUE.equals(rawMine);
    if (rawPageToken == null || rawPageToken.isEmpty()) {
      return new ValidationOutcome.Valid<>(
          new StudioPageRequest(mineOnly, effectivePageSize, Optional.empty()));
    }
    if (!StudioValidationSupport.isValidOpaquePageToken(rawPageToken)) {
      return new ValidationOutcome.Invalid<>(INVALID_PAGE_TOKEN_DETAIL);
    }
    return new ValidationOutcome.Valid<>(
        new StudioPageRequest(mineOnly, effectivePageSize, Optional.of(rawPageToken)));
  }

  private sealed interface ValidationOutcome<V>
      permits ValidationOutcome.Valid, ValidationOutcome.Invalid {
    record Valid<V>(V value) implements ValidationOutcome<V> {}

    record Invalid<V>(String detail) implements ValidationOutcome<V> {}
  }
}
