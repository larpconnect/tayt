package org.larpconnect.tayt.server.auth;

import java.net.URI;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.AuthenticatedUserResponse;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.auth.StudioRegistrationPolicyResponse;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;

/**
 * Pure logic operations supporting {@link DefaultAuthSessionService} and {@code :server} Spring
 * Security OAuth2 adapters (principal routing, callback query-bound checks, provider cache error
 * mapping, and canonical callback URI resolution) without I/O.
 */
public final class AuthFlowSupport {
  /** Maximum accepted OAuth 2.0 authorization {@code code} query parameter length. */
  public static final int MAX_CODE_LENGTH = 2048;

  /** Maximum accepted OAuth 2.0 {@code state} query parameter length. */
  public static final int MAX_STATE_LENGTH = 512;

  /** Maximum accepted OAuth 2.0 {@code error} query parameter length. */
  public static final int MAX_ERROR_LENGTH = 128;

  /** Maximum accepted OAuth 2.0 {@code error_description} query parameter length. */
  public static final int MAX_ERROR_DESCRIPTION_LENGTH = 1024;

  private AuthFlowSupport() {}

  /** Routes a nullable {@link TaytAuthenticatedPrincipal} to authenticated or anonymous paths. */
  public static <R> R routePrincipal(
      @Nullable TaytAuthenticatedPrincipal principal,
      Function<TaytAuthenticatedPrincipal, R> onAuthenticated,
      Supplier<R> onUnauthenticated) {
    if (principal == null) {
      return onUnauthenticated.get();
    }
    return onAuthenticated.apply(principal);
  }

  /** Extracts a cacheable provider or throws an uncacheable failure for {@code AsyncCache}. */
  public static OauthProviderRecord requireResolvedProvider(OauthProviderResolution resolution) {
    return switch (resolution) {
      case OauthProviderResolution.Resolved(var provider) -> provider;
      case OauthProviderResolution.IssuerMismatch(var persisted, var configured) ->
          throw ProviderResolutionException.issuerMismatch(persisted, configured);
      case OauthProviderResolution.Unavailable ignored ->
          throw ProviderResolutionException.unavailable();
    };
  }

  /**
   * Unwraps a failed provider {@code AsyncCache} computation into a sealed resolution or throws.
   */
  public static OauthProviderResolution mapProviderCacheFailure(ExecutionException ex) {
    var cause = ex.getCause();
    if (cause instanceof ProviderResolutionException failed) {
      return failed.toResolution();
    }
    if (cause instanceof RuntimeException runtime) {
      throw runtime;
    }
    throw new IllegalStateException("Unexpected error resolving OAuth provider", cause);
  }

  /** Classified outcome of pure OAuth 2.0 callback parameter and cookie-presence validation. */
  public sealed interface CallbackValidation
      permits CallbackValidation.Valid,
          CallbackValidation.InvalidParams,
          CallbackValidation.UpstreamError,
          CallbackValidation.MissingCookie {
    /** Parameters and binding cookie presence are valid for TX 1 handshake consumption. */
    record Valid() implements CallbackValidation {}

    /** Callback query parameters are duplicated, oversized, missing, or blank. */
    record InvalidParams(String detail) implements CallbackValidation {}

    /** Identity provider redirected back with a non-blank {@code error} parameter. */
    record UpstreamError(@Nullable String state) implements CallbackValidation {}

    /** Required {@code tayt_oauth_state} browser-binding cookie is absent or blank. */
    record MissingCookie() implements CallbackValidation {}
  }

  /**
   * Validates raw multi-valued OAuth callback query parameters and browser-binding cookie presence,
   * rejecting duplicate query parameters before inspecting single values.
   */
  public static CallbackValidation validateCallbackParameters(
      @Nullable String @Nullable [] codes,
      @Nullable String @Nullable [] states,
      @Nullable String @Nullable [] errors,
      @Nullable String @Nullable [] errorDescriptions,
      @Nullable String rawBindingToken) {
    if (hasDuplicateParam(codes)
        || hasDuplicateParam(states)
        || hasDuplicateParam(errors)
        || hasDuplicateParam(errorDescriptions)) {
      return new CallbackValidation.InvalidParams("Duplicate OAuth callback parameter");
    }
    return classifySingleCallbackParameters(
        firstOrNull(codes),
        firstOrNull(states),
        firstOrNull(errors),
        firstOrNull(errorDescriptions),
        rawBindingToken);
  }

  private static CallbackValidation classifySingleCallbackParameters(
      @Nullable String code,
      @Nullable String state,
      @Nullable String error,
      @Nullable String errorDescription,
      @Nullable String rawBindingToken) {
    if (exceedsCallbackBounds(code, state, error, errorDescription)) {
      return new CallbackValidation.InvalidParams(
          "OAuth callback parameter exceeds maximum length");
    }
    if (error != null && !error.isBlank()) {
      return new CallbackValidation.UpstreamError(state);
    }
    if (isBlank(code) || isBlank(state)) {
      return new CallbackValidation.InvalidParams("OAuth callback requires code and state");
    }
    if (isBlank(rawBindingToken)) {
      return new CallbackValidation.MissingCookie();
    }
    return new CallbackValidation.Valid();
  }

  private static boolean hasDuplicateParam(@Nullable String @Nullable [] values) {
    return values != null && values.length > 1;
  }

  private static @Nullable String firstOrNull(@Nullable String @Nullable [] values) {
    return values == null || values.length == 0 ? null : values[0];
  }

  private static boolean isBlank(@Nullable String value) {
    return value == null || value.isBlank();
  }

  /** Returns {@code true} when any OAuth callback query parameter exceeds OpenAPI bounds. */
  public static boolean exceedsCallbackBounds(
      @Nullable String code,
      @Nullable String state,
      @Nullable String error,
      @Nullable String errorDescription) {
    return exceedsLength(code, MAX_CODE_LENGTH)
        || exceedsLength(state, MAX_STATE_LENGTH)
        || exceedsLength(error, MAX_ERROR_LENGTH)
        || exceedsLength(errorDescription, MAX_ERROR_DESCRIPTION_LENGTH);
  }

  /**
   * Maps an optional userland RLS snapshot and Studio registration settings to an authenticated or
   * stale-cookie session result.
   */
  public static SessionLookupResult toSessionLookupResult(
      Optional<UserAccountSnapshot> snapshot,
      boolean googleLoginEnabled,
      StudioRegistrationSettings studioRegistrationSettings) {
    if (snapshot.isEmpty()) {
      return new SessionLookupResult.Unauthenticated(googleLoginEnabled, true);
    }
    var account = snapshot.orElseThrow();
    var response =
        new AuthenticatedUserResponse(
            account.publicId(),
            account.displayName(),
            account.primaryEmail(),
            account.onboardingCompleted(),
            account.instanceAdmin());
    var policy = toStudioRegistrationPolicy(account, studioRegistrationSettings);
    return new SessionLookupResult.Authenticated(googleLoginEnabled, response, policy);
  }

  /** Computes the Studio registration policy and quota summary for an authenticated User. */
  public static StudioRegistrationPolicyResponse toStudioRegistrationPolicy(
      UserAccountSnapshot account, StudioRegistrationSettings settings) {
    var canCreateStudio = canCreateStudio(account, settings);
    var canRequestStudio = canRequestStudio(account, settings);
    return new StudioRegistrationPolicyResponse(
        settings.mode(),
        settings.maxOwnedStudiosPerUser(),
        account.ownedStudioCount(),
        canCreateStudio,
        settings.maxOpenRequestsPerUser(),
        account.openRequestCount(),
        canRequestStudio);
  }

  private static boolean canCreateStudio(
      UserAccountSnapshot account, StudioRegistrationSettings settings) {
    return account.instanceAdmin()
        || (settings.mode() == StudioRegistrationMode.SELF_SERVE
            && account.onboardingCompleted()
            && account.ownedStudioCount() < settings.maxOwnedStudiosPerUser());
  }

  private static boolean canRequestStudio(
      UserAccountSnapshot account, StudioRegistrationSettings settings) {
    return !account.instanceAdmin()
        && account.onboardingCompleted()
        && settings.mode() == StudioRegistrationMode.ADMIN_APPROVAL
        && account.openRequestCount() < settings.maxOpenRequestsPerUser()
        && (long) account.ownedStudioCount() + account.openRequestCount()
            < settings.maxOwnedStudiosPerUser();
  }

  /**
   * Resolves the canonical callback redirect URI ({@code <publicBaseUrl>/api/auth/callback/google})
   * without introducing duplicate path slashes.
   */
  public static String resolveCallbackRedirectUri(URI publicBaseUrl) {
    var base = stripTrailingSlashes(publicBaseUrl.toString());
    return base + AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH;
  }

  private static boolean exceedsLength(@Nullable String value, int maxLength) {
    return value != null && value.length() > maxLength;
  }

  private static String stripTrailingSlashes(String value) {
    var end = value.length();
    while (end > 0 && value.charAt(end - 1) == '/') {
      end--;
    }
    return value.substring(0, end);
  }

  private static final class ProviderResolutionException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final boolean issuerMismatch;
    private final String persistedIssuerUri;
    private final String configuredIssuerUri;

    private ProviderResolutionException(
        boolean issuerMismatch, String persistedIssuerUri, String configuredIssuerUri) {
      super(issuerMismatch ? "OAuth provider issuer mismatch" : "OAuth provider unavailable");
      this.issuerMismatch = issuerMismatch;
      this.persistedIssuerUri = persistedIssuerUri;
      this.configuredIssuerUri = configuredIssuerUri;
    }

    private static ProviderResolutionException issuerMismatch(
        String persistedIssuerUri, String configuredIssuerUri) {
      return new ProviderResolutionException(true, persistedIssuerUri, configuredIssuerUri);
    }

    private static ProviderResolutionException unavailable() {
      return new ProviderResolutionException(false, "", "");
    }

    private OauthProviderResolution toResolution() {
      return issuerMismatch
          ? new OauthProviderResolution.IssuerMismatch(persistedIssuerUri, configuredIssuerUri)
          : new OauthProviderResolution.Unavailable();
    }
  }
}
