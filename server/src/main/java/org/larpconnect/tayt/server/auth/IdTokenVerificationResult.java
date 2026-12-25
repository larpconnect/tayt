package org.larpconnect.tayt.server.auth;

import com.google.errorprone.annotations.Immutable;

/** Sealed result returned by {@link OidcIdTokenVerifier#verify(String, java.net.URI, String)}. */
@Immutable
public sealed interface IdTokenVerificationResult
    permits IdTokenVerificationResult.Verified,
        IdTokenVerificationResult.Rejected,
        IdTokenVerificationResult.Unavailable {

  /**
   * ID token signature, standard JWT claims, {@code nonce}, and {@code email_verified = true}
   * checks all succeeded.
   *
   * @param identity verified OIDC subject, email, and derived display name
   */
  @Immutable
  record Verified(VerifiedOidcIdentity identity) implements IdTokenVerificationResult {}

  /**
   * ID token verification failed closed due to invalid signature, claims, or token syntax.
   *
   * @param reason safe diagnostic rejection description
   */
  @Immutable
  record Rejected(String reason) implements IdTokenVerificationResult {
    /** Validates that {@code reason} is not blank. */
    public Rejected {
      if (reason.isBlank()) {
        throw new IllegalArgumentException("Verification rejection reason must not be blank");
      }
    }
  }

  /**
   * Upstream JWKS retrieval failed due to network error or upstream outage.
   *
   * @param detail safe diagnostic unavailability description
   */
  @Immutable
  record Unavailable(String detail) implements IdTokenVerificationResult {
    /** Validates that {@code detail} is not blank. */
    public Unavailable {
      if (detail.isBlank()) {
        throw new IllegalArgumentException("Verification unavailability detail must not be blank");
      }
    }
  }
}
