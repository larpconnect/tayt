package org.larpconnect.tayt.server.auth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthenticatedUserResponse;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Pure logic operations supporting {@link DefaultAuthService} routing, callback parameter
 * validation, maxLength enforcement, OIDC URI construction, and sealed result mapping without I/O.
 */
final class AuthFlowSupport {
  static final int MAX_CODE_LENGTH = 2048;
  static final int MAX_STATE_LENGTH = 512;
  static final int MAX_ERROR_LENGTH = 128;
  static final int MAX_ERROR_DESCRIPTION_LENGTH = 1024;

  private static final String OIDC_SCOPE = "openid email profile";
  private static final String RESPONSE_TYPE_CODE = "code";
  private static final String PKCE_METHOD_S256 = "S256";

  private AuthFlowSupport() {}

  /** Continuation receiving validated callback {@code code}, {@code state}, and binding token. */
  @FunctionalInterface
  interface ValidCallbackHandler<R> {
    R handle(String code, String state, String rawBindingToken);
  }

  /** Routes a nullable raw session cookie token to missing, blank, or present continuations. */
  static <T> T routeSessionToken(
      @Nullable String rawSessionToken,
      Supplier<T> onMissing,
      Supplier<T> onBlank,
      Function<String, T> onPresent) {
    if (rawSessionToken == null) {
      return onMissing.get();
    }
    if (rawSessionToken.isBlank()) {
      return onBlank.get();
    }
    return onPresent.apply(rawSessionToken);
  }

  /** Routes an {@link Optional} to present or absent continuations. */
  static <V, R> R routeOptional(Optional<V> value, Function<V, R> onPresent, Supplier<R> onAbsent) {
    if (value.isPresent()) {
      return onPresent.apply(value.orElseThrow());
    }
    return onAbsent.get();
  }

  /** Routes a boolean configuration check to enabled or disabled continuations. */
  static <R> R routeConfigured(boolean configured, Supplier<R> onConfigured, Supplier<R> onAbsent) {
    return configured ? onConfigured.get() : onAbsent.get();
  }

  /** Routes an {@link OauthProviderResolution} to resolved, issuer mismatch, or unavailable. */
  static <R> R routeProviderResolution(
      OauthProviderResolution resolution,
      Function<OauthProviderRecord, R> onResolved,
      Supplier<R> onIssuerMismatch,
      Supplier<R> onUnavailable) {
    return switch (resolution) {
      case OauthProviderResolution.Resolved(var provider) -> onResolved.apply(provider);
      case OauthProviderResolution.IssuerMismatch ignored -> onIssuerMismatch.get();
      case OauthProviderResolution.Unavailable ignored -> onUnavailable.get();
    };
  }

  /** Extracts a cacheable provider or throws an uncacheable failure for {@code AsyncCache}. */
  static OauthProviderRecord requireResolvedProvider(OauthProviderResolution resolution) {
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
  static OauthProviderResolution mapProviderCacheFailure(ExecutionException ex) {
    var cause = ex.getCause();
    if (cause instanceof ProviderResolutionException failed) {
      return failed.toResolution();
    }
    if (cause instanceof RuntimeException runtime) {
      throw runtime;
    }
    throw new IllegalStateException("Unexpected error resolving OAuth provider", cause);
  }

  /** Routes an {@link OidcDiscoveryResult} to success or failure continuations. */
  static <R> R routeDiscovery(
      OidcDiscoveryResult result,
      Function<OidcProviderMetadata, R> onFound,
      Function<String, R> onFailed) {
    return switch (result) {
      case OidcDiscoveryResult.Found(var metadata) -> onFound.apply(metadata);
      case OidcDiscoveryResult.Failed(var reason) -> onFailed.apply(reason);
    };
  }

  /** Routes an {@link OidcTokenExchangeResult} to success, client failure, or outage handlers. */
  static <R> R routeTokenExchange(
      OidcTokenExchangeResult result,
      Function<String, R> onExchanged,
      Function<String, R> onFailed,
      Function<String, R> onUnavailable) {
    return switch (result) {
      case OidcTokenExchangeResult.Exchanged(var idToken) -> onExchanged.apply(idToken);
      case OidcTokenExchangeResult.Failed(var reason) -> onFailed.apply(reason);
      case OidcTokenExchangeResult.Unavailable(var detail) -> onUnavailable.apply(detail);
    };
  }

  /** Routes an {@link IdTokenVerificationResult} to verified, rejected, or outage handlers. */
  static <R> R routeIdTokenVerification(
      IdTokenVerificationResult result,
      Function<VerifiedOidcIdentity, R> onVerified,
      Function<String, R> onRejected,
      Function<String, R> onUnavailable) {
    return switch (result) {
      case IdTokenVerificationResult.Verified(var identity) -> onVerified.apply(identity);
      case IdTokenVerificationResult.Rejected(var reason) -> onRejected.apply(reason);
      case IdTokenVerificationResult.Unavailable(var detail) -> onUnavailable.apply(detail);
    };
  }

  /** Routes an {@link OidcProvisionOutcome} to provisioned or email-conflict continuations. */
  static <R> R routeProvisionOutcome(
      OidcProvisionOutcome outcome, Supplier<R> onProvisioned, Supplier<R> onEmailConflict) {
    return switch (outcome) {
      case OidcProvisionOutcome.Provisioned ignored -> onProvisioned.get();
      case OidcProvisionOutcome.EmailAlreadyRegistered ignored -> onEmailConflict.get();
    };
  }

  /** Invokes {@code action} iff {@code condition} is {@code true}. */
  static void ifTrue(boolean condition, Runnable action) {
    if (condition) {
      action.run();
    }
  }

  /**
   * Validates raw OAuth 2.0 callback query parameters (including OpenAPI {@code maxLength} bounds)
   * and browser correlation cookie token before touching persistence.
   */
  static <R> R routeCallbackParameters(
      @Nullable String code,
      @Nullable String state,
      @Nullable String rawBindingToken,
      @Nullable String error,
      @Nullable String errorDescription,
      ValidCallbackHandler<R> onValid,
      BiFunction<String, String, R> onUpstreamErrorWithHandshake,
      Function<String, R> onBadRequest,
      Function<String, R> onUnauthorized) {
    if (exceedsBounds(code, state, error, errorDescription)) {
      return onBadRequest.apply("Invalid OAuth callback parameters");
    }
    if (isNonBlank(error) || isNonBlank(errorDescription)) {
      return routeUpstreamError(state, rawBindingToken, onUpstreamErrorWithHandshake, onBadRequest);
    }
    if (code == null || code.isBlank() || state == null || state.isBlank()) {
      return onBadRequest.apply("Missing required OAuth callback parameters");
    }
    return routeBindingToken(
        rawBindingToken, token -> onValid.handle(code, state, token), onUnauthorized);
  }

  private static <R> R routeUpstreamError(
      @Nullable String state,
      @Nullable String rawBindingToken,
      BiFunction<String, String, R> onUpstreamErrorWithHandshake,
      Function<String, R> onBadRequest) {
    if (state != null
        && !state.isBlank()
        && rawBindingToken != null
        && !rawBindingToken.isBlank()) {
      return onUpstreamErrorWithHandshake.apply(state, rawBindingToken);
    }
    return onBadRequest.apply("Google authentication was cancelled or failed");
  }

  /** Invokes {@code consumer} iff {@code value} is non-null and non-blank. */
  static void ifNonBlank(@Nullable String value, Consumer<String> consumer) {
    if (value != null && !value.isBlank()) {
      consumer.accept(value);
    }
  }

  /** Maps an optional userland RLS snapshot to an authenticated or stale-cookie session result. */
  static SessionLookupResult toSessionLookupResult(
      Optional<UserAccountSnapshot> snapshot, boolean googleLoginEnabled) {
    if (snapshot.isEmpty()) {
      return new SessionLookupResult.Unauthenticated(googleLoginEnabled, true);
    }
    var account = snapshot.orElseThrow();
    var response =
        new AuthenticatedUserResponse(
            account.publicId(),
            account.displayName(),
            account.primaryEmail(),
            account.onboardingCompleted());
    return new SessionLookupResult.Authenticated(googleLoginEnabled, response);
  }

  /**
   * Resolves the canonical callback redirect URI ({@code <publicBaseUrl>/api/auth/callback/google})
   * without introducing duplicate path slashes.
   */
  static String resolveCallbackRedirectUri(URI publicBaseUrl) {
    var base = stripTrailingSlashes(publicBaseUrl.toString());
    return base + AuthController.GOOGLE_CALLBACK_PATH;
  }

  /** Builds the Google OIDC authorization redirect URI with PKCE {@code S256} and {@code nonce}. */
  static URI buildAuthorizationUri(
      URI authorizationEndpoint,
      String clientId,
      String redirectUri,
      String state,
      String nonce,
      String codeChallenge) {
    return UriComponentsBuilder.fromUri(authorizationEndpoint)
        .queryParam("response_type", RESPONSE_TYPE_CODE)
        .queryParam("scope", OIDC_SCOPE)
        .queryParam("client_id", clientId)
        .queryParam("redirect_uri", redirectUri)
        .queryParam("state", state)
        .queryParam("nonce", nonce)
        .queryParam("code_challenge", codeChallenge)
        .queryParam("code_challenge_method", PKCE_METHOD_S256)
        .encode(StandardCharsets.UTF_8)
        .build()
        .toUri();
  }

  private static boolean exceedsBounds(
      @Nullable String code,
      @Nullable String state,
      @Nullable String error,
      @Nullable String errorDescription) {
    return exceedsLength(code, MAX_CODE_LENGTH)
        || exceedsLength(state, MAX_STATE_LENGTH)
        || exceedsLength(error, MAX_ERROR_LENGTH)
        || exceedsLength(errorDescription, MAX_ERROR_DESCRIPTION_LENGTH);
  }

  private static boolean exceedsLength(@Nullable String value, int maxLength) {
    return value != null && value.length() > maxLength;
  }

  private static <R> R routeBindingToken(
      @Nullable String rawBindingToken,
      Function<String, R> onPresent,
      Function<String, R> onUnauthorized) {
    if (rawBindingToken == null || rawBindingToken.isBlank()) {
      return onUnauthorized.apply("Missing authentication correlation cookie");
    }
    return onPresent.apply(rawBindingToken);
  }

  private static boolean isNonBlank(@Nullable String value) {
    return value != null && !value.isBlank();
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
