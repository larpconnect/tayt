package org.larpconnect.tayt.server.auth;

import com.google.errorprone.annotations.Immutable;
import java.util.Locale;

/**
 * Immutable verified OIDC identity claims extracted from a cryptographically verified ID token.
 *
 * @param subject non-blank immutable OIDC {@code sub} claim
 * @param email normalized lowercase verified {@code email} claim
 * @param displayName non-blank display name derived from {@code name}, {@code given_name}, or
 *     {@code email}
 */
@Immutable
public record VerifiedOidcIdentity(String subject, String email, String displayName) {
  /** Normalizes and validates non-blank identity fields. */
  public VerifiedOidcIdentity {
    subject = requireNonBlankTrimmed("subject", subject);
    email = requireNonBlankTrimmed("email", email).toLowerCase(Locale.ROOT);
    displayName = requireNonBlankTrimmed("displayName", displayName);
  }

  private static String requireNonBlankTrimmed(String fieldName, String value) {
    var trimmed = value.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    return trimmed;
  }
}
