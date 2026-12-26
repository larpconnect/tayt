package org.larpconnect.tayt.server.auth;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link AuthService} implementing the Thin-Spring BFF Google OIDC orchestration with
 * cached immutable provider resolution, concurrency limiting on login initiation, split {@code
 * tayt_admin} transactions, conditional {@code tayt_oauth_state} cookie clearing, structured
 * constant-reason audit logging, and {@code tayt_user} RLS session inspection.
 */
public final class DefaultAuthService implements AuthService {
  static final Duration PROVIDER_CACHE_TTL = Duration.ofMinutes(5);

  private static final String GOOGLE_PROVIDER_KEY = "google";
  private static final long MAX_PROVIDER_CACHE_ENTRIES = 4L;

  private final Logger logger = LoggerFactory.getLogger(DefaultAuthService.class);
  private final GoogleOidcSettings settings;
  private final AuthHttpSettings authHttpSettings;
  private final OidcDiscoveryClient oidcDiscoveryClient;
  private final GoogleOidcClient googleOidcClient;
  private final OidcIdTokenVerifier oidcIdTokenVerifier;
  private final AdminAuthRepository adminAuthRepository;
  private final UserAccountRepository userAccountRepository;
  private final OpaqueTokenGenerator tokenGenerator;
  private final Clock clock;
  private final AsyncCache<String, OauthProviderRecord> providerCache;

  private DefaultAuthService(
      GoogleOidcSettings settings,
      AuthHttpSettings authHttpSettings,
      OidcDiscoveryClient oidcDiscoveryClient,
      GoogleOidcClient googleOidcClient,
      OidcIdTokenVerifier oidcIdTokenVerifier,
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      OpaqueTokenGenerator tokenGenerator,
      Clock clock,
      AsyncCache<String, OauthProviderRecord> providerCache) {
    this.settings = settings;
    this.authHttpSettings = authHttpSettings;
    this.oidcDiscoveryClient = oidcDiscoveryClient;
    this.googleOidcClient = googleOidcClient;
    this.oidcIdTokenVerifier = oidcIdTokenVerifier;
    this.adminAuthRepository = adminAuthRepository;
    this.userAccountRepository = userAccountRepository;
    this.tokenGenerator = tokenGenerator;
    this.clock = clock;
    this.providerCache = providerCache;
  }

  /**
   * Creates a new {@link DefaultAuthService} wired with OIDC clients, dual-schema repositories,
   * token generator, UTC clock, and monotonic system cache ticker.
   */
  public static AuthService create(
      GoogleOidcSettings settings,
      AuthHttpSettings authHttpSettings,
      OidcDiscoveryClient oidcDiscoveryClient,
      GoogleOidcClient googleOidcClient,
      OidcIdTokenVerifier oidcIdTokenVerifier,
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      OpaqueTokenGenerator tokenGenerator,
      Clock clock) {
    return create(
        settings,
        authHttpSettings,
        oidcDiscoveryClient,
        googleOidcClient,
        oidcIdTokenVerifier,
        adminAuthRepository,
        userAccountRepository,
        tokenGenerator,
        clock,
        OidcCacheTickers.systemTicker());
  }

  static DefaultAuthService create(
      GoogleOidcSettings settings,
      AuthHttpSettings authHttpSettings,
      OidcDiscoveryClient oidcDiscoveryClient,
      GoogleOidcClient googleOidcClient,
      OidcIdTokenVerifier oidcIdTokenVerifier,
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      OpaqueTokenGenerator tokenGenerator,
      Clock clock,
      Ticker ticker) {
    var cache =
        OidcCacheTickers.<String, OauthProviderRecord>createAsyncCache(
            PROVIDER_CACHE_TTL, MAX_PROVIDER_CACHE_ENTRIES, ticker);
    return new DefaultAuthService(
        settings,
        authHttpSettings,
        oidcDiscoveryClient,
        googleOidcClient,
        oidcIdTokenVerifier,
        adminAuthRepository,
        userAccountRepository,
        tokenGenerator,
        clock,
        cache);
  }

  @Override
  public SessionLookupResult inspectSession(@Nullable String rawSessionToken) {
    var googleLoginEnabled = settings.isConfigured();
    return AuthFlowSupport.routeSessionToken(
        rawSessionToken,
        () -> new SessionLookupResult.Unauthenticated(googleLoginEnabled, false),
        () -> new SessionLookupResult.Unauthenticated(googleLoginEnabled, true),
        token -> lookupActiveSession(token, googleLoginEnabled));
  }

  /**
   * Initiates the Google OIDC authorization code flow.
   *
   * <p>The default concurrency limit ({@code 3}) is intentionally bounded below the 5-connection
   * {@code tayt_admin} HikariCP pool so unauthenticated login starts (which may wait on cold OIDC
   * discovery) cannot starve session lookups, OAuth callbacks, logouts, or readiness probes. Pair
   * this server-side bulkhead with per-client edge rate limiting before alpha/beta release.
   */
  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.auth.login.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public LoginStartResult initiateGoogleLogin() {
    return AuthFlowSupport.routeConfigured(
        settings.isConfigured(),
        this::resolveProviderForLogin,
        () -> {
          logger.warn("event=auth.login_start.unavailable reason=unconfigured");
          return new LoginStartResult.Unavailable("Google sign-in is not configured");
        });
  }

  @Override
  public CallbackResult completeGoogleCallback(
      @Nullable String code,
      @Nullable String state,
      @Nullable String rawBindingToken,
      @Nullable String error,
      @Nullable String errorDescription) {
    return AuthFlowSupport.routeConfigured(
        settings.isConfigured(),
        () -> validateCallbackInputs(code, state, rawBindingToken, error, errorDescription),
        () -> {
          logger.warn("event=auth.callback.unavailable reason=unconfigured");
          return new CallbackResult.Unavailable("Google sign-in is not configured", false);
        });
  }

  @Override
  public void logout(@Nullable String rawSessionToken) {
    AuthFlowSupport.ifNonBlank(rawSessionToken, this::revokeSession);
  }

  private SessionLookupResult lookupActiveSession(
      String rawSessionToken, boolean googleLoginEnabled) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    var session = adminAuthRepository.findActiveSession(tokenHash, clock.instant());
    return AuthFlowSupport.routeOptional(
        session,
        activeSession -> loadUserSnapshot(activeSession, googleLoginEnabled),
        () -> new SessionLookupResult.Unauthenticated(googleLoginEnabled, true));
  }

  private SessionLookupResult loadUserSnapshot(
      UserSessionRecord session, boolean googleLoginEnabled) {
    var snapshot = userAccountRepository.findAccountById(session.userId());
    return AuthFlowSupport.toSessionLookupResult(snapshot, googleLoginEnabled);
  }

  private LoginStartResult resolveProviderForLogin() {
    var resolution = fetchProviderFromCache();
    return AuthFlowSupport.routeProviderResolution(
        resolution,
        this::discoverEndpointsForLogin,
        () -> {
          logger.error("event=auth.provider.issuer_mismatch");
          return new LoginStartResult.Unavailable("Google sign-in provider is unavailable");
        },
        () -> {
          logger.warn("event=auth.login_start.unavailable reason=provider_unavailable");
          return new LoginStartResult.Unavailable("Google sign-in provider is unavailable");
        });
  }

  private OauthProviderResolution fetchProviderFromCache() {
    var future = providerCache.get(GOOGLE_PROVIDER_KEY, this::loadProvider);
    try {
      return new OauthProviderResolution.Resolved(future.get());
    } catch (ExecutionException ex) {
      providerCache.asMap().remove(GOOGLE_PROVIDER_KEY, future);
      return AuthFlowSupport.mapProviderCacheFailure(ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return new OauthProviderResolution.Unavailable();
    }
  }

  private OauthProviderRecord loadProvider(String providerKey) {
    var resolution =
        adminAuthRepository.resolveEnabledProviderForIssuer(
            providerKey, settings.issuerUriString());
    return AuthFlowSupport.requireResolvedProvider(resolution);
  }

  private LoginStartResult discoverEndpointsForLogin(OauthProviderRecord provider) {
    var discovery = oidcDiscoveryClient.discover(settings.issuerUri());
    return AuthFlowSupport.routeDiscovery(
        discovery,
        metadata -> persistAuthorizationHandshake(provider, metadata),
        ignored -> {
          logger.warn("event=auth.login_start.unavailable reason=discovery_unavailable");
          return new LoginStartResult.Unavailable("Google OIDC discovery is currently unavailable");
        });
  }

  private LoginStartResult persistAuthorizationHandshake(
      OauthProviderRecord provider, OidcProviderMetadata metadata) {
    var state = tokenGenerator.nextToken();
    var browserBindingToken = tokenGenerator.nextToken();
    var nonce = tokenGenerator.nextToken();
    var pkceCodeVerifier = tokenGenerator.nextToken();
    var createdAt = clock.instant();
    var ttl = settings.authorizationRequestTtl();
    var redirectUri = AuthFlowSupport.resolveCallbackRedirectUri(authHttpSettings.publicBaseUrl());
    adminAuthRepository.saveAuthorizationRequest(
        TokenDigests.sha256(state),
        TokenDigests.sha256(browserBindingToken),
        provider.id(),
        nonce,
        pkceCodeVerifier,
        redirectUri,
        createdAt,
        createdAt.plus(ttl));
    var authorizationUri =
        AuthFlowSupport.buildAuthorizationUri(
            metadata.authorizationEndpoint(),
            settings.clientId(),
            redirectUri,
            state,
            nonce,
            TokenDigests.pkceS256Challenge(pkceCodeVerifier));
    return new LoginStartResult.Redirect(authorizationUri, browserBindingToken, ttl);
  }

  private CallbackResult validateCallbackInputs(
      @Nullable String code,
      @Nullable String state,
      @Nullable String rawBindingToken,
      @Nullable String error,
      @Nullable String errorDescription) {
    return AuthFlowSupport.routeCallbackParameters(
        code,
        state,
        rawBindingToken,
        error,
        errorDescription,
        this::consumeHandshakeTx1,
        this::handleUpstreamErrorWithHandshake,
        detail -> {
          logger.warn("event=auth.callback.rejected reason=invalid_callback_parameters");
          return new CallbackResult.BadRequest(detail, false);
        },
        detail -> {
          logger.warn("event=auth.callback.rejected reason=missing_binding_cookie");
          return new CallbackResult.Unauthorized(detail, false);
        });
  }

  private CallbackResult handleUpstreamErrorWithHandshake(String state, String rawBindingToken) {
    var consumed =
        adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256(state), TokenDigests.sha256(rawBindingToken), clock.instant());
    logger.warn("event=auth.callback.rejected reason=upstream_error");
    return new CallbackResult.BadRequest(
        "Google authentication was cancelled or failed", consumed.isPresent());
  }

  private CallbackResult consumeHandshakeTx1(String code, String state, String rawBindingToken) {
    var consumed =
        adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256(state), TokenDigests.sha256(rawBindingToken), clock.instant());
    return AuthFlowSupport.routeOptional(
        consumed,
        handshake -> discoverEndpointsForCallback(code, handshake),
        () -> {
          logger.warn("event=auth.callback.rejected reason=invalid_or_expired_state");
          return new CallbackResult.Unauthorized("Invalid or expired authentication state", false);
        });
  }

  private CallbackResult discoverEndpointsForCallback(
      String code, OauthAuthorizationRequestRecord handshake) {
    var discovery = oidcDiscoveryClient.discover(settings.issuerUri());
    return AuthFlowSupport.routeDiscovery(
        discovery,
        metadata -> exchangeCodeForIdToken(code, handshake, metadata),
        ignored -> {
          logger.warn("event=auth.callback.unavailable reason=discovery_unavailable");
          return new CallbackResult.Unavailable(
              "Google OIDC discovery is currently unavailable", true);
        });
  }

  private CallbackResult exchangeCodeForIdToken(
      String code, OauthAuthorizationRequestRecord handshake, OidcProviderMetadata metadata) {
    var exchangeResult =
        googleOidcClient.exchangeAuthorizationCode(
            metadata.tokenEndpoint(), code, handshake.pkceCodeVerifier(), handshake.redirectUri());
    return AuthFlowSupport.routeTokenExchange(
        exchangeResult,
        idToken -> verifyIdToken(idToken, handshake, metadata),
        detail -> {
          logger.warn("event=auth.callback.rejected reason=token_exchange_failed");
          return new CallbackResult.Unauthorized(detail, true);
        },
        detail -> {
          logger.warn("event=auth.callback.unavailable reason=token_exchange_unavailable");
          return new CallbackResult.Unavailable(detail, true);
        });
  }

  private CallbackResult verifyIdToken(
      String idToken, OauthAuthorizationRequestRecord handshake, OidcProviderMetadata metadata) {
    var verificationResult =
        oidcIdTokenVerifier.verify(idToken, metadata.jwksUri(), handshake.nonce());
    return AuthFlowSupport.routeIdTokenVerification(
        verificationResult,
        identity -> provisionUserAndSessionTx2(handshake, identity),
        detail -> {
          logger.warn("event=auth.callback.rejected reason=id_token_rejected");
          return new CallbackResult.Unauthorized(detail, true);
        },
        detail -> {
          logger.warn("event=auth.callback.unavailable reason=jwks_unavailable");
          return new CallbackResult.Unavailable(detail, true);
        });
  }

  private CallbackResult provisionUserAndSessionTx2(
      OauthAuthorizationRequestRecord handshake, VerifiedOidcIdentity identity) {
    var rawSessionToken = tokenGenerator.nextToken();
    var createdAt = clock.instant();
    var sessionTtl = authHttpSettings.sessionTtl();
    var provisionRequest =
        OidcProvisionRequest.create(
            handshake.providerId(),
            identity.subject(),
            identity.email(),
            identity.displayName(),
            TokenDigests.sha256(rawSessionToken),
            createdAt,
            createdAt.plus(sessionTtl));
    var outcome = adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(provisionRequest);
    return AuthFlowSupport.routeProvisionOutcome(
        outcome,
        () -> {
          logger.info("event=auth.login.succeeded");
          return new CallbackResult.Authenticated(rawSessionToken, sessionTtl);
        },
        () -> {
          logger.warn("event=auth.callback.conflict reason=email_already_registered");
          return new CallbackResult.Conflict(
              "An account with this email address already exists", true);
        });
  }

  private void revokeSession(String rawSessionToken) {
    var deleted = adminAuthRepository.deleteSession(TokenDigests.sha256(rawSessionToken));
    AuthFlowSupport.ifTrue(deleted, () -> logger.info("event=auth.logout.revoked"));
  }
}
