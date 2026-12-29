package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

/**
 * Pure validation, normalization, SQL-conflict classification, and continuation-routing helpers for
 * Instance Admin and Studio persistence.
 */
final class StudioDatabaseSupport {
  static final int MAX_DISPLAY_NAME_LENGTH = 120;
  static final int MAX_DESCRIPTION_LENGTH = 2000;
  static final int MAX_PAGE_SIZE = 100;
  private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";
  private static final String STUDIOS_ALIAS_CONSTRAINT = "studios_alias_key";

  private StudioDatabaseSupport() {}

  record ActorEligibility(boolean instanceAdmin, boolean onboardingCompleted) {}

  static String normalizeDisplayName(String value) {
    if (ControlCharacters.containsControlChar(value)) {
      throw new IllegalArgumentException("displayName must not contain control characters");
    }
    var stripped = value.strip();
    if (stripped.isEmpty()) {
      throw new IllegalArgumentException("displayName must not be blank");
    }
    if (stripped.length() > MAX_DISPLAY_NAME_LENGTH) {
      throw new IllegalArgumentException(
          "displayName must be at most " + MAX_DISPLAY_NAME_LENGTH + " characters");
    }
    return stripped;
  }

  static Optional<String> normalizeOptionalDescription(Optional<String> description) {
    return description.flatMap(raw -> MultilineText.normalizeOptional(raw, MAX_DESCRIPTION_LENGTH));
  }

  static String normalizeEmail(String fieldName, String value) {
    if (ControlCharacters.containsControlChar(value)) {
      throw new IllegalArgumentException(fieldName + " must not contain control characters");
    }
    var normalized = BasicEmails.normalize(value);
    if (!BasicEmails.isValid(normalized)) {
      throw new IllegalArgumentException(fieldName + " must be a valid email address");
    }
    return normalized;
  }

  static Optional<String> normalizeOptionalEmail(String fieldName, Optional<String> email) {
    return email.map(raw -> normalizeEmail(fieldName, raw));
  }

  static ImmutableSet<String> normalizeEmails(ImmutableSet<String> emails) {
    return emails.stream()
        .map(raw -> normalizeEmail("bootstrapEmail", raw))
        .collect(ImmutableSet.toImmutableSet());
  }

  static String requireNonBlankPageToken(String token) {
    if (token.isBlank() || ControlCharacters.containsControlChar(token)) {
      throw new IllegalArgumentException("nextPageToken must not be blank or contain controls");
    }
    return token;
  }

  static int requirePositiveInt(String fieldName, int value) {
    if (value <= 0) {
      throw new IllegalArgumentException(fieldName + " must be positive: " + value);
    }
    return value;
  }

  static int requireNonNegativeInt(String fieldName, int value) {
    if (value < 0) {
      throw new IllegalArgumentException(fieldName + " must not be negative: " + value);
    }
    return value;
  }

  static int requireValidPageSize(int pageSize) {
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw new IllegalArgumentException(
          "pageSize must be between 1 and " + MAX_PAGE_SIZE + ": " + pageSize);
    }
    return pageSize;
  }

  static int fetchLimit(int pageSize) {
    return pageSize + 1;
  }

  static void requireUpdateTimeNotBeforeCreateTime(Instant createTime, Instant updateTime) {
    if (updateTime.isBefore(createTime)) {
      throw new IllegalArgumentException("updateTime must not be before createTime");
    }
  }

  static OffsetDateTime toUtcOffsetDateTime(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static boolean isAliasDuplicateConflict(DataIntegrityViolationException ex) {
    if (!(ex instanceof DuplicateKeyException) && !hasSqlState(ex, UNIQUE_VIOLATION_SQL_STATE)) {
      return false;
    }
    var serverError = findPostgresServerError(ex);
    if (serverError != null) {
      return STUDIOS_ALIAS_CONSTRAINT.equals(serverError.getConstraint());
    }
    return mentionsAliasConstraint(ex);
  }

  static CreateStudioOutcome executeTranslatingAliasConflict(Supplier<CreateStudioOutcome> action) {
    try {
      return action.get();
    } catch (AliasConflictException conflict) {
      return new CreateStudioOutcome.AliasAlreadyExists();
    }
  }

  static int routeNonEmptyEmails(
      ImmutableSet<String> normalizedEmails, Function<ImmutableSet<String>, Integer> onNonEmpty) {
    if (normalizedEmails.isEmpty()) {
      return 0;
    }
    return onNonEmpty.apply(normalizedEmails);
  }

  static CreateStudioOutcome routeActorLocked(
      boolean locked, Supplier<CreateStudioOutcome> onLocked) {
    if (!locked) {
      return new CreateStudioOutcome.ActorNotFound();
    }
    return onLocked.get();
  }

  static CreateStudioOutcome routeActorEligibility(
      CreateStudioCommand command,
      ActorEligibility eligibility,
      Supplier<CreateStudioOutcome> onInstanceAdmin,
      Supplier<CreateStudioOutcome> onEligibleRegularUser) {
    if (eligibility.instanceAdmin()) {
      return onInstanceAdmin.get();
    }
    if (command.ownerEmail().isPresent()) {
      return new CreateStudioOutcome.OwnerEmailForbidden();
    }
    if (!eligibility.onboardingCompleted()) {
      return new CreateStudioOutcome.OnboardingRequired();
    }
    if (!command.allowSelfServe()) {
      return new CreateStudioOutcome.RegistrationRestricted();
    }
    return onEligibleRegularUser.get();
  }

  static CreateStudioOutcome routeOptionalOwnerEmail(
      Optional<String> ownerEmail,
      Function<String, CreateStudioOutcome> onOwnerEmail,
      Supplier<CreateStudioOutcome> onSelfOwned) {
    if (ownerEmail.isPresent()) {
      return onOwnerEmail.apply(ownerEmail.orElseThrow());
    }
    return onSelfOwned.get();
  }

  static CreateStudioOutcome routeResolvedOwner(
      Optional<UserId> resolvedOwner, Function<UserId, CreateStudioOutcome> onFound) {
    if (resolvedOwner.isEmpty()) {
      return new CreateStudioOutcome.OwnerEmailNotFound();
    }
    return onFound.apply(resolvedOwner.orElseThrow());
  }

  static CreateStudioOutcome routeQuotaCheck(
      int ownedStudioCount,
      int maxOwnedStudiosPerUser,
      Supplier<CreateStudioOutcome> onWithinQuota) {
    if (ownedStudioCount >= maxOwnedStudiosPerUser) {
      return new CreateStudioOutcome.QuotaExceeded(ownedStudioCount, maxOwnedStudiosPerUser);
    }
    return onWithinQuota.get();
  }

  static CreateStudioOutcome.Created createdOutcome(
      CreateStudioCommand command, UserId ownerUserId) {
    var studio =
        new StudioRecord(
            command.studioId(),
            command.publicStudioId(),
            command.alias(),
            command.displayName(),
            command.description(),
            ownerUserId.equals(command.actorUserId()),
            command.now(),
            command.now());
    return new CreateStudioOutcome.Created(studio);
  }

  static StudioPageResult routePageToken(
      @Nullable String rawPageToken,
      Function<Optional<StudioPageCursor>, StudioPageResult> onValidCursor) {
    if (rawPageToken == null || rawPageToken.isEmpty()) {
      return onValidCursor.apply(Optional.empty());
    }
    var decoded = StudioPageCursor.decode(rawPageToken);
    if (decoded.isEmpty()) {
      return new StudioPageResult.InvalidPageToken();
    }
    return onValidCursor.apply(decoded);
  }

  private static boolean hasSqlState(Throwable throwable, String expectedSqlState) {
    Throwable current = throwable;
    while (current != null) {
      if (current instanceof SQLException sqlEx && expectedSqlState.equals(sqlEx.getSQLState())) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private static @Nullable ServerErrorMessage findPostgresServerError(Throwable throwable) {
    Throwable current = throwable;
    while (current != null) {
      if (current instanceof PSQLException psqlEx) {
        var serverError = psqlEx.getServerErrorMessage();
        if (serverError != null) {
          return serverError;
        }
      }
      current = current.getCause();
    }
    return null;
  }

  private static boolean mentionsAliasConstraint(Throwable throwable) {
    Throwable current = throwable;
    while (current != null) {
      var message = current.getMessage();
      if (message != null && message.contains(STUDIOS_ALIAS_CONSTRAINT)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }
}
