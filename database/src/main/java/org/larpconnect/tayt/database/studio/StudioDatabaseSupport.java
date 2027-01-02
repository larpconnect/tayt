package org.larpconnect.tayt.database.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.StudioInviteId;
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
  static final Instant MIN_CURSOR_INSTANT = Instant.parse("0001-01-01T00:00:00Z");
  static final Instant MAX_CURSOR_INSTANT = Instant.parse("9999-12-31T23:59:59.999999Z");
  private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";
  private static final ImmutableSet<String> ALIAS_UNIQUE_CONSTRAINTS =
      ImmutableSet.of(
          "reserved_studio_aliases_pkey",
          "studios_alias_key",
          "studio_request_open_aliases_alias_key");

  private StudioDatabaseSupport() {}

  record ActorEligibility(boolean instanceAdmin, boolean onboardingCompleted) {}

  record LockedInvite(StudioInviteId inviteId, Instant createTime, Instant expireTime) {}

  record InviteRedemptionState(
      boolean redeemed, boolean revoked, boolean emailRestricted, boolean verifiedEmailMatches) {}

  static String normalizeDisplayName(String value) {
    checkArgument(
        !ControlCharacters.containsControlChar(value),
        "displayName must not contain control characters");
    var stripped = value.strip();
    checkArgument(!stripped.isEmpty(), "displayName must not be blank");
    checkArgument(
        stripped.length() <= MAX_DISPLAY_NAME_LENGTH,
        "displayName must be at most %s characters",
        MAX_DISPLAY_NAME_LENGTH);
    return stripped;
  }

  static Optional<String> normalizeOptionalDescription(Optional<String> description) {
    return description.flatMap(raw -> MultilineText.normalizeOptional(raw, MAX_DESCRIPTION_LENGTH));
  }

  static String normalizeEmail(String fieldName, String value) {
    checkArgument(
        !ControlCharacters.containsControlChar(value),
        "%s must not contain control characters",
        fieldName);
    var normalized = BasicEmails.normalize(value);
    checkArgument(BasicEmails.isValid(normalized), "%s must be a valid email address", fieldName);
    return normalized;
  }

  static Optional<String> normalizeOptionalEmail(String fieldName, Optional<String> email) {
    return email.map(raw -> normalizeEmail(fieldName, raw));
  }

  static void requireNotBothOwnerEmailAndInviteToken(
      Optional<String> ownerEmail, Optional<String> inviteTokenHashBase64Url) {
    checkArgument(
        !(ownerEmail.isPresent() && inviteTokenHashBase64Url.isPresent()),
        "ownerEmail and inviteTokenHashBase64Url must not both be present");
  }

  static ImmutableSet<String> normalizeEmails(ImmutableSet<String> emails) {
    return emails.stream()
        .map(raw -> normalizeEmail("bootstrapEmail", raw))
        .collect(ImmutableSet.toImmutableSet());
  }

  static String requireNonBlankPageToken(String token) {
    checkArgument(
        !token.isBlank() && !ControlCharacters.containsControlChar(token),
        "nextPageToken must not be blank or contain controls");
    return token;
  }

  static int requirePositiveInt(String fieldName, int value) {
    checkArgument(value > 0, "%s must be positive: %s", fieldName, value);
    return value;
  }

  static int requireNonNegativeInt(String fieldName, int value) {
    checkArgument(value >= 0, "%s must not be negative: %s", fieldName, value);
    return value;
  }

  static int requireValidPageSize(int pageSize) {
    checkArgument(
        pageSize >= 1 && pageSize <= MAX_PAGE_SIZE,
        "pageSize must be between 1 and %s: %s",
        MAX_PAGE_SIZE,
        pageSize);
    return pageSize;
  }

  static int fetchLimit(int pageSize) {
    return pageSize + 1;
  }

  static void requireUpdateTimeNotBeforeCreateTime(Instant createTime, Instant updateTime) {
    checkArgument(!updateTime.isBefore(createTime), "updateTime must not be before createTime");
  }

  static OffsetDateTime toUtcOffsetDateTime(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static boolean isWithinCursorBounds(Instant instant) {
    return !instant.isBefore(MIN_CURSOR_INSTANT) && !instant.isAfter(MAX_CURSOR_INSTANT);
  }

  static boolean isAliasDuplicateConflict(DataIntegrityViolationException ex) {
    if (!(ex instanceof DuplicateKeyException) && !hasSqlState(ex, UNIQUE_VIOLATION_SQL_STATE)) {
      return false;
    }
    var serverError = findPostgresServerError(ex);
    if (serverError != null) {
      var constraint = serverError.getConstraint();
      return constraint != null && ALIAS_UNIQUE_CONSTRAINTS.contains(constraint);
    }
    return mentionsAliasConstraint(ex);
  }

  static boolean isReservedAliasDuplicateConflict(DataIntegrityViolationException ex) {
    if (!(ex instanceof DuplicateKeyException) && !hasSqlState(ex, UNIQUE_VIOLATION_SQL_STATE)) {
      return false;
    }
    var serverError = findPostgresServerError(ex);
    if (serverError != null) {
      var constraint = serverError.getConstraint();
      return constraint == null || ALIAS_UNIQUE_CONSTRAINTS.contains(constraint);
    }
    return true;
  }

  static <T> T executeTranslatingAliasConflict(Supplier<T> action, Supplier<T> onAliasConflict) {
    try {
      return action.get();
    } catch (AliasConflictException conflict) {
      return onAliasConflict.get();
    }
  }

  static CreateStudioOutcome executeTranslatingAliasConflict(Supplier<CreateStudioOutcome> action) {
    return executeTranslatingAliasConflict(action, CreateStudioOutcome.AliasAlreadyExists::new);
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

  static <T> void runIfPresent(Optional<T> value, Consumer<T> action) {
    value.ifPresent(action);
  }

  static CreateStudioOutcome routeInviteOrStandardPolicy(
      CreateStudioCommand command,
      ActorEligibility eligibility,
      Function<String, CreateStudioOutcome> onInviteRedemption,
      Supplier<CreateStudioOutcome> onInstanceAdmin,
      Supplier<CreateStudioOutcome> onEligibleRegularUser) {
    if (command.inviteTokenHashBase64Url().isPresent()) {
      if (!eligibility.onboardingCompleted()) {
        return new CreateStudioOutcome.OnboardingRequired();
      }
      return onInviteRedemption.apply(command.inviteTokenHashBase64Url().orElseThrow());
    }
    return routeActorEligibility(command, eligibility, onInstanceAdmin, onEligibleRegularUser);
  }

  static CreateStudioOutcome routeLockedInvite(
      Optional<LockedInvite> lockedInvite, Function<LockedInvite, CreateStudioOutcome> onFound) {
    if (lockedInvite.isEmpty()) {
      return new CreateStudioOutcome.InviteNotFound();
    }
    return onFound.apply(lockedInvite.orElseThrow());
  }

  static CreateStudioOutcome routeInviteEligibility(
      Instant expireTime,
      InviteRedemptionState state,
      Instant now,
      Supplier<CreateStudioOutcome> onUsable) {
    if (state.redeemed()) {
      return new CreateStudioOutcome.InviteAlreadyRedeemed();
    }
    if (state.revoked()) {
      return new CreateStudioOutcome.InviteRevoked();
    }
    if (!now.isBefore(expireTime)) {
      return new CreateStudioOutcome.InviteExpired();
    }
    if (state.emailRestricted() && !state.verifiedEmailMatches()) {
      return new CreateStudioOutcome.InviteEmailMismatch();
    }
    return onUsable.get();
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
    return switch (command.registrationMode()) {
      case SELF_SERVE -> onEligibleRegularUser.get();
      case ADMIN_APPROVAL -> new CreateStudioOutcome.ApprovalRequired();
      case ADMIN_ONLY, INVITE_ONLY -> new CreateStudioOutcome.RegistrationRestricted();
    };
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
      CreateStudioCommand command, UserId ownerUserId, Optional<StudioInviteId> redeemedInviteId) {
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
    return new CreateStudioOutcome.Created(studio, redeemedInviteId);
  }

  static StudioPageResult routePageToken(
      @Nullable String rawPageToken,
      Function<Optional<StudioPageCursor>, StudioPageResult> onValidCursor) {
    if (Strings.isNullOrEmpty(rawPageToken)) {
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
      if (message != null && ALIAS_UNIQUE_CONSTRAINTS.stream().anyMatch(message::contains)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }
}
