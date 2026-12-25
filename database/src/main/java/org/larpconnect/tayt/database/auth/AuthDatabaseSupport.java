package org.larpconnect.tayt.database.auth;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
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

  static OffsetDateTime toUtcOffsetDateTime(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static boolean hasDeletedRows(int deletedCount) {
    return deletedCount > 0;
  }

  static <T> Optional<T> mapIfPresent(Optional<T> candidate, UnaryOperator<T> onPresent) {
    if (candidate.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(onPresent.apply(candidate.orElseThrow()));
  }

  static OauthProviderRecord syncIfIssuerChanged(
      OauthProviderRecord existing,
      String targetIssuerUri,
      Consumer<OauthProviderRecord> updateAction) {
    if (existing.issuerUri().equals(targetIssuerUri)) {
      return existing;
    }
    var updated =
        new OauthProviderRecord(
            existing.id(),
            existing.providerKey(),
            targetIssuerUri,
            existing.displayName(),
            existing.enabled());
    updateAction.accept(updated);
    return updated;
  }

  static <T> T resolveOrFallback(Optional<T> existing, Supplier<T> onAbsent) {
    if (existing.isPresent()) {
      return existing.orElseThrow();
    }
    return onAbsent.get();
  }

  static <T> T resolveOrTransform(
      Optional<T> existing, UnaryOperator<T> onPresent, Supplier<T> onAbsent) {
    if (existing.isPresent()) {
      return onPresent.apply(existing.orElseThrow());
    }
    return onAbsent.get();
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
