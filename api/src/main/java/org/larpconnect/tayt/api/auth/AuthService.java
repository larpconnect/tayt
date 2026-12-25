package org.larpconnect.tayt.api.auth;

import org.jspecify.annotations.Nullable;

/**
 * Port interface decoupling the {@code :api} HTTP authentication boundary from {@code :server} OIDC
 * orchestration and {@code :database} persistence.
 */
public interface AuthService {
  /**
   * Evaluates the optional raw browser session cookie token and returns the current session state.
   *
   * @param rawSessionToken raw opaque token extracted from the session cookie, or {@code null} when
   *     no session cookie was sent
   * @return authenticated user projection or unauthenticated status with optional cookie-clear flag
   */
  SessionLookupResult inspectSession(@Nullable String rawSessionToken);

  /**
   * Initiates a Google OIDC login handshake with PKCE {@code S256}, cryptographic {@code state},
   * and {@code nonce}.
   *
   * @return upstream authorization redirect URI or a {@code 503} unavailability outcome
   */
  LoginStartResult initiateGoogleLogin();

  /**
   * Completes the Google OIDC authorization code callback, verifies the browser-bound correlation
   * token and ID token, provisions or resolves the User, and issues a fresh opaque session token.
   *
   * @param code optional authorization code query parameter
   * @param state optional anti-CSRF state query parameter
   * @param rawBindingToken optional raw opaque browser correlation token extracted from the {@code
   *     tayt_oauth_state} cookie
   * @param error optional upstream OAuth 2.0 error code
   * @param errorDescription optional upstream OAuth 2.0 error description
   * @return minted session token and TTL, or a {@code 400}/{@code 401}/{@code 503} problem outcome
   */
  CallbackResult completeGoogleCallback(
      @Nullable String code,
      @Nullable String state,
      @Nullable String rawBindingToken,
      @Nullable String error,
      @Nullable String errorDescription);

  /**
   * Revokes the server-side session associated with {@code rawSessionToken} if present.
   *
   * @param rawSessionToken raw opaque token extracted from the session cookie, or {@code null} when
   *     absent
   */
  void logout(@Nullable String rawSessionToken);
}
