package org.larpconnect.tayt.api.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;

/**
 * Discriminated immutable JSON payload returned by {@code GET /api/auth/session}, matching the
 * closed {@code AuthSessionResponse} {@code oneOf} schema in {@code openapi.json}.
 */
@Immutable
public sealed interface AuthSessionResponse
    permits AuthSessionResponse.Unauthenticated, AuthSessionResponse.Authenticated {

  /** Returns whether the caller holds an active authenticated session. */
  @JsonProperty("authenticated")
  boolean authenticated();

  /** Returns whether Google OIDC login is currently enabled on the server. */
  @JsonProperty("googleLoginEnabled")
  boolean googleLoginEnabled();

  /**
   * Closed JSON payload returned when no active session exists.
   *
   * @param googleLoginEnabled whether Google OIDC sign-in is enabled
   */
  @Immutable
  @JsonPropertyOrder({"authenticated", "googleLoginEnabled"})
  record Unauthenticated(boolean googleLoginEnabled) implements AuthSessionResponse {
    @Override
    @JsonProperty("authenticated")
    public boolean authenticated() {
      return false;
    }
  }

  /**
   * Closed JSON payload returned when an active authenticated session exists.
   *
   * @param googleLoginEnabled whether Google OIDC sign-in is enabled
   * @param user authenticated User's public profile and primary email
   * @param studioRegistration active instance-level Studio registration policy and quota summary
   */
  @Immutable
  @JsonPropertyOrder({"authenticated", "googleLoginEnabled", "user", "studioRegistration"})
  record Authenticated(
      boolean googleLoginEnabled,
      AuthenticatedUserResponse user,
      StudioRegistrationPolicyResponse studioRegistration)
      implements AuthSessionResponse {
    @Override
    @JsonProperty("authenticated")
    public boolean authenticated() {
      return true;
    }
  }
}
