package org.larpconnect.tayt.database.auth;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.springframework.dao.DuplicateKeyException;

/** Pure validation, normalization, and continuation-routing helpers for auth persistence. */
final class AuthDatabaseSupport {
  static final int SHA_256_BYTE_LENGTH = 32;

  private AuthDatabaseSupport() {}

  static String normalizeLowercaseKey(String fieldName, String value) {
    return requireNonBlankTrimmed(fieldName, value).toLowerCase(Locale.ROOT);
  }

  static String requireNonBlankTrimmed(String fieldName, String value) {
    var trimmed = value.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    return trimmed;
  }

  static byte[] requireSha256Hash(String fieldName, byte[] hash) {
    if (hash.length != SHA_256_BYTE_LENGTH) {
      throw new IllegalArgumentException(
          fieldName + " must be exactly " + SHA_256_BYTE_LENGTH + " bytes");
    }
    return Arrays.copyOf(hash, hash.length);
  }

  static String requireSha256Base64Url(String fieldName, String encoded) {
    var trimmed = requireNonBlankTrimmed(fieldName, encoded);
    var decoded = TokenDigests.decodeBase64Url(trimmed);
    var validated = requireSha256Hash(fieldName, decoded);
    return TokenDigests.encodeBase64Url(validated);
  }

  static void requireExpiryAfterCreated(Instant createdAt, Instant expiresAt) {
    if (!expiresAt.isAfter(createdAt)) {
      throw new IllegalArgumentException("expiresAt must be strictly after createdAt");
    }
  }

  static int requirePositiveBatchSize(int batchSize) {
    if (batchSize <= 0) {
      throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
    }
    return batchSize;
  }

  static OffsetDateTime toUtcOffsetDateTime(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static boolean hasDeletedRows(int deletedCount) {
    return deletedCount > 0;
  }

  static OauthProviderResolution routeProviderLookup(
      Optional<OauthProviderRecord> existing,
      String expectedIssuerUri,
      Function<OauthProviderRecord, OauthProviderResolution> onIssuerDiffers) {
    if (existing.isEmpty()) {
      return new OauthProviderResolution.Unavailable();
    }
    var provider = existing.orElseThrow();
    if (provider.issuerUri().equals(expectedIssuerUri)) {
      return new OauthProviderResolution.Resolved(provider);
    }
    return onIssuerDiffers.apply(provider);
  }

  static OauthProviderResolution routeUnboundIssuerUpdate(
      OauthProviderRecord provider,
      String expectedIssuerUri,
      int updatedRows,
      Supplier<OauthProviderResolution> onUpdateMissed) {
    if (updatedRows == 1) {
      return new OauthProviderResolution.Resolved(provider.withIssuerUri(expectedIssuerUri));
    }
    return onUpdateMissed.get();
  }

  static OauthProviderResolution resolveRereadProvider(
      Optional<OauthProviderRecord> reread, String expectedIssuerUri) {
    if (reread.isEmpty()) {
      return new OauthProviderResolution.Unavailable();
    }
    var provider = reread.orElseThrow();
    if (provider.issuerUri().equals(expectedIssuerUri)) {
      return new OauthProviderResolution.Resolved(provider);
    }
    return new OauthProviderResolution.IssuerMismatch(provider.issuerUri(), expectedIssuerUri);
  }

  static OidcProvisionOutcome routeIdentityLookup(
      Optional<UserId> existingUserId,
      Function<UserId, OidcProvisionOutcome> onExistingUser,
      Supplier<OidcProvisionOutcome> onMissingIdentity) {
    if (existingUserId.isPresent()) {
      return onExistingUser.apply(existingUserId.orElseThrow());
    }
    return onMissingIdentity.get();
  }

  static OidcProvisionOutcome routeEmailAvailability(
      boolean emailExists, Supplier<OidcProvisionOutcome> onEmailAvailable) {
    if (emailExists) {
      return new OidcProvisionOutcome.EmailAlreadyRegistered();
    }
    return onEmailAvailable.get();
  }

  static <T> Optional<T> routeProfilePresent(
      Optional<UserProfileRecord> profile, Function<UserProfileRecord, Optional<T>> onPresent) {
    if (profile.isEmpty()) {
      return Optional.empty();
    }
    return onPresent.apply(profile.orElseThrow());
  }

  static Optional<OnboardingCompletionRecord> combineOnboardingCompletion(
      UserProfileRecord profile, Optional<Instant> completeTime) {
    if (completeTime.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new OnboardingCompletionRecord(profile, completeTime.orElseThrow()));
  }

  static <T> T retryOnceOnDuplicateKey(
      Supplier<T> action, Consumer<DuplicateKeyException> onRetry) {
    try {
      return action.get();
    } catch (DuplicateKeyException conflict) {
      onRetry.accept(conflict);
      return action.get();
    }
  }
}
