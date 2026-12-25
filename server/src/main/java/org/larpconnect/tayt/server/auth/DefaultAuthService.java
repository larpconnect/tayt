package org.larpconnect.tayt.server.auth;

import java.time.Clock;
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
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.UserAccountRepository;

/**
 * Default {@link AuthService} implementing the Thin-Spring BFF Google OIDC orchestration across
 * split {@code tayt_admin} transactions (TX 1 state consumption, lock-free outbound OIDC exchange
 * and JWKS verification, TX 2 atomic 3NF-5NF provisioning and session issuance) and {@code
 * tayt_user} RLS session inspection.
 */
public final class DefaultAuthService implements AuthService {
  private static final String GOOGLE_PROVIDER_KEY = "google";

  private final GoogleOidcSettings settings;
  private final AuthHttpSettings authHttpSettings;
  private final OidcDiscoveryClient oidcDiscoveryClient;
  private final GoogleOidcClient googleOidcClient;
  private final OidcIdTokenVerifier oidcIdTokenVerifier;
  private final AdminAuthRepository adminAuthRepository;
  private final UserAccountRepository userAccountRepository;
  private final OpaqueTokenGenerator tokenGenerator;
  private final Clock clock;

  private DefaultAuthService(
      GoogleOidcSettings settings,
      AuthHttpSettings authHttpSettings,
      OidcDiscoveryClient oidcDiscoveryClient,
      GoogleOidcClient googleOidcClient,
      OidcIdTokenVerifier oidcIdTokenVerifier,
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      OpaqueTokenGenerator tokenGenerator,
      Clock clock) {
    this.settings = settings;
    this.authHttpSettings = authHttpSettings;
    this.oidcDiscoveryClient = oidcDiscoveryClient;
    this.googleOidcClient = googleOidcClient;
    this.oidcIdTokenVerifier = oidcIdTokenVerifier;
    this.adminAuthRepository = adminAuthRepository;
    this.userAccountRepository = userAccountRepository;
    this.tokenGenerator = tokenGenerator;
    this.clock = clock;
  }

  /**
   * Creates a new {@link DefaultAuthService} wired with OIDC clients, dual-schema repositories,
   * token generator, and UTC clock.
   *
   * @param settings immutable Google OIDC settings
   * @param authHttpSettings immutable HTTP cookie and public base URL settings
   * @param oidcDiscoveryClient lazy OIDC discovery client
   * @param googleOidcClient OIDC token exchange client
   * @param oidcIdTokenVerifier RS256 JWKS ID-token verifier
   * @param adminAuthRepository {@code tayt_admin} authentication and session repository
   * @param userAccountRepository {@code tayt_user} RLS user account repository
   * @param tokenGenerator cryptographic opaque token generator
   * @param clock UTC clock
   * @return configured {@link AuthService}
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
    return new DefaultAuthService(
        settings,
        authHttpSettings,
        oidcDiscoveryClient,
        googleOidcClient,
        oidcIdTokenVerifier,
        adminAuthRepository,
        userAccountRepository,
        tokenGenerator,
        clock);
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

  @Override
  public LoginStartResult initiateGoogleLogin() {
    return AuthFlowSupport.routeConfigured(
        settings.isConfigured(),
        this::resolveProviderForLogin,
        () -> new LoginStartResult.Unavailable("Google sign-in is not configured"));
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
        () -> new CallbackResult.Unavailable("Google sign-in is not configured"));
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
    var provider =
        adminAuthRepository.syncProviderIssuerUri(GOOGLE_PROVIDER_KEY, settings.issuerUriString());
    return AuthFlowSupport.routeOptional(
        provider,
        this::discoverEndpointsForLogin,
        () -> new LoginStartResult.Unavailable("Google sign-in provider is unavailable"));
  }

  private LoginStartResult discoverEndpointsForLogin(OauthProviderRecord provider) {
    var discovery = oidcDiscoveryClient.discover(settings.issuerUri());
    return AuthFlowSupport.routeDiscovery(
        discovery,
        metadata -> persistAuthorizationHandshake(provider, metadata),
        ignored ->
            new LoginStartResult.Unavailable("Google OIDC discovery is currently unavailable"));
  }

  private LoginStartResult persistAuthorizationHandshake(
      OauthProviderRecord provider, OidcProviderMetadata metadata) {
    var state = tokenGenerator.nextToken();
    var browserBindingToken = tokenGenerator.nextToken();
    var nonce = tokenGenerator.nextToken();
    var pkceCodeVerifier = tokenGenerator.nextToken();
    var stateHash = TokenDigests.sha256(state);
    var browserBindingHash = TokenDigests.sha256(browserBindingToken);
    var codeChallenge = TokenDigests.pkceS256Challenge(pkceCodeVerifier);
    var redirectUri = AuthFlowSupport.resolveCallbackRedirectUri(authHttpSettings.publicBaseUrl());
    var createdAt = clock.instant();
    var ttl = settings.authorizationRequestTtl();
    var expiresAt = createdAt.plus(ttl);
    adminAuthRepository.saveAuthorizationRequest(
        stateHash,
        browserBindingHash,
        provider.id(),
        nonce,
        pkceCodeVerifier,
        redirectUri,
        createdAt,
        expiresAt);
    var authorizationUri =
        AuthFlowSupport.buildAuthorizationUri(
            metadata.authorizationEndpoint(),
            settings.clientId(),
            redirectUri,
            state,
            nonce,
            codeChallenge);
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
        CallbackResult.BadRequest::new,
        CallbackResult.Unauthorized::new);
  }

  private CallbackResult consumeHandshakeTx1(String code, String state, String rawBindingToken) {
    var stateHash = TokenDigests.sha256(state);
    var browserBindingHash = TokenDigests.sha256(rawBindingToken);
    var consumed =
        adminAuthRepository.consumeAuthorizationRequest(
            stateHash, browserBindingHash, clock.instant());
    return AuthFlowSupport.routeOptional(
        consumed,
        handshake -> discoverEndpointsForCallback(code, handshake),
        () -> new CallbackResult.Unauthorized("Invalid or expired authentication state"));
  }

  private CallbackResult discoverEndpointsForCallback(
      String code, OauthAuthorizationRequestRecord handshake) {
    var discovery = oidcDiscoveryClient.discover(settings.issuerUri());
    return AuthFlowSupport.routeDiscovery(
        discovery,
        metadata -> exchangeCodeForIdToken(code, handshake, metadata),
        ignored ->
            new CallbackResult.Unavailable("Google OIDC discovery is currently unavailable"));
  }

  private CallbackResult exchangeCodeForIdToken(
      String code, OauthAuthorizationRequestRecord handshake, OidcProviderMetadata metadata) {
    var exchangeResult =
        googleOidcClient.exchangeAuthorizationCode(
            metadata.tokenEndpoint(), code, handshake.pkceCodeVerifier(), handshake.redirectUri());
    return AuthFlowSupport.routeTokenExchange(
        exchangeResult,
        idToken -> verifyIdToken(idToken, handshake, metadata),
        CallbackResult.Unauthorized::new,
        CallbackResult.Unavailable::new);
  }

  private CallbackResult verifyIdToken(
      String idToken, OauthAuthorizationRequestRecord handshake, OidcProviderMetadata metadata) {
    var verificationResult =
        oidcIdTokenVerifier.verify(idToken, metadata.jwksUri(), handshake.nonce());
    return AuthFlowSupport.routeIdTokenVerification(
        verificationResult,
        identity -> provisionUserAndSessionTx2(handshake, identity),
        CallbackResult.Unauthorized::new,
        CallbackResult.Unavailable::new);
  }

  private CallbackResult provisionUserAndSessionTx2(
      OauthAuthorizationRequestRecord handshake, VerifiedOidcIdentity identity) {
    var rawSessionToken = tokenGenerator.nextToken();
    var sessionTokenHash = TokenDigests.sha256(rawSessionToken);
    var createdAt = clock.instant();
    var sessionTtl = authHttpSettings.sessionTtl();
    var sessionExpiresAt = createdAt.plus(sessionTtl);
    var provisionRequest =
        OidcProvisionRequest.create(
            handshake.providerId(),
            identity.subject(),
            identity.email(),
            identity.displayName(),
            sessionTokenHash,
            createdAt,
            sessionExpiresAt);
    adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(provisionRequest);
    return new CallbackResult.Authenticated(rawSessionToken, sessionTtl);
  }

  private void revokeSession(String rawSessionToken) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    adminAuthRepository.deleteSession(tokenHash);
  }
}
