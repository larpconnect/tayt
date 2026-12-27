package org.larpconnect.tayt.api.auth;

import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;

/**
 * Canonical route metadata for authentication protocol ceremonies owned by {@code :server}'s Spring
 * Security {@code SecurityFilterChain} rather than Spring MVC {@code @RestController} methods.
 *
 * <p>Used by {@code :api}'s split OpenAPI route-parity guard (which excludes these filter-owned
 * routes from MVC mapping parity) and {@code :server}'s combined route-parity guard (which verifies
 * that MVC routes plus active security ceremony routes match {@code openapi.json} 1:1 with zero
 * overlap).
 */
public final class AuthCeremonyRoutes {
  /** Base URI for Spring Security OAuth2 authorization initiation ({@code /{registrationId}}). */
  public static final String LOGIN_BASE_URI = "/api/auth/login";

  /** Base URI for Spring Security OAuth2 redirection callbacks ({@code /{registrationId}}). */
  public static final String CALLBACK_BASE_URI = "/api/auth/callback";

  /** Canonical path for initiating Google OIDC login. */
  public static final String GOOGLE_LOGIN_PATH = LOGIN_BASE_URI + "/google";

  /** Canonical path for completing Google OIDC authorization callbacks. */
  public static final String GOOGLE_CALLBACK_PATH = CALLBACK_BASE_URI + "/google";

  /** Canonical path for revoking an active browser session. */
  public static final String LOGOUT_PATH = "/api/auth/logout";

  /** Immutable set of all HTTP method + path pairs owned by the Spring Security filter chain. */
  public static final ImmutableSet<CeremonyRoute> ALL =
      ImmutableSet.of(
          new CeremonyRoute("GET", GOOGLE_LOGIN_PATH),
          new CeremonyRoute("GET", GOOGLE_CALLBACK_PATH),
          new CeremonyRoute("POST", LOGOUT_PATH));

  private AuthCeremonyRoutes() {}

  /**
   * Immutable HTTP method and path descriptor for a filter-owned authentication ceremony route.
   *
   * @param method uppercase HTTP method (for example, {@code GET} or {@code POST})
   * @param path canonical OpenAPI path string
   */
  @Immutable
  public record CeremonyRoute(String method, String path) {}
}
