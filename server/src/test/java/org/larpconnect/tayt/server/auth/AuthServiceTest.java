package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.auth.AuthenticatedUserResponse;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.util.UriComponentsBuilder;

@ExtendWith(MockitoExtension.class)
final class AuthServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final URI ISSUER_URI = URI.create("https://accounts.google.com");
  private static final String BINDING_TOKEN = "binding_token_12345678901234567890123456789";
  private static final byte[] bindingHash = TokenDigests.sha256(BINDING_TOKEN);
  private static final OidcProviderMetadata METADATA =
      new OidcProviderMetadata(
          "https://accounts.google.com",
          URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
          URI.create("https://oauth2.googleapis.com/token"),
          URI.create("https://www.googleapis.com/oauth2/v3/certs"));

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private OidcDiscoveryClient discoveryClient;
  @Mock private GoogleOidcClient googleOidcClient;
  @Mock private OidcIdTokenVerifier idTokenVerifier;
  @Mock private AdminAuthRepository adminAuthRepository;
  @Mock private UserAccountRepository userAccountRepository;
  @Mock private OpaqueTokenGenerator tokenGenerator;

  @Test
  void inspectSession_missingCookieWhenConfigured_skipsDatabaseWithoutClearingCookie() {
    var result = configuredService().inspectSession(null);

    assertThat(result).isEqualTo(new SessionLookupResult.Unauthenticated(true, false));
    verifyNoInteractions(adminAuthRepository, userAccountRepository);
  }

  @Test
  void inspectSession_blankCookieWhenConfigured_skipsDatabaseAndClearsCookie() {
    var result = configuredService().inspectSession("   ");

    assertThat(result).isEqualTo(new SessionLookupResult.Unauthenticated(true, true));
    verifyNoInteractions(adminAuthRepository, userAccountRepository);
  }

  @Test
  void inspectSession_missingCookieWhenUnconfigured_reportsGoogleLoginDisabled() {
    var result = createService(unconfiguredSettings(), defaultHttpSettings()).inspectSession(null);

    assertThat(result).isEqualTo(new SessionLookupResult.Unauthenticated(false, false));
    verifyNoInteractions(adminAuthRepository, userAccountRepository);
  }

  @Test
  void inspectSession_unknownSession_returnsUnauthenticatedWithClearCookie() {
    when(adminAuthRepository.findActiveSession(TokenDigests.sha256("unknown-token"), NOW))
        .thenReturn(Optional.empty());

    var result = configuredService().inspectSession("unknown-token");

    assertThat(result).isEqualTo(new SessionLookupResult.Unauthenticated(true, true));
  }

  @Test
  void inspectSession_orphanedSession_returnsUnauthenticatedWithClearCookie() {
    var userId = uuidGenerator.nextUserId();
    when(adminAuthRepository.findActiveSession(TokenDigests.sha256("orphaned-token"), NOW))
        .thenReturn(
            Optional.of(new UserSessionRecord(userId, NOW.minusSeconds(60), NOW.plusSeconds(600))));
    when(userAccountRepository.findAccountById(userId)).thenReturn(Optional.empty());

    var result = configuredService().inspectSession("orphaned-token");

    assertThat(result).isEqualTo(new SessionLookupResult.Unauthenticated(true, true));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void inspectSession_activeSession_exposesPublicUuidV4AndOnboardingStatusFromRlsSnapshot(
      boolean onboardingCompleted) {
    var rawToken = "valid-session-token";
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    when(adminAuthRepository.findActiveSession(TokenDigests.sha256(rawToken), NOW))
        .thenReturn(
            Optional.of(new UserSessionRecord(userId, NOW.minusSeconds(60), NOW.plusSeconds(600))));
    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Alice", "alice@example.com", onboardingCompleted)));

    var result = configuredService().inspectSession(rawToken);

    assertThat(result)
        .isEqualTo(
            new SessionLookupResult.Authenticated(
                true,
                new AuthenticatedUserResponse(
                    publicId, "Alice", "alice@example.com", onboardingCompleted)));
  }

  @Test
  void initiateGoogleLogin_unconfigured_returnsUnavailable() {
    var result = createService(unconfiguredSettings(), defaultHttpSettings()).initiateGoogleLogin();

    assertThat(result).isInstanceOf(LoginStartResult.Unavailable.class);
    verifyNoInteractions(adminAuthRepository, discoveryClient);
  }

  @Test
  void initiateGoogleLogin_disabledProvider_returnsUnavailable() {
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            "google", "https://accounts.google.com"))
        .thenReturn(new OauthProviderResolution.Unavailable());

    var result = configuredService().initiateGoogleLogin();

    assertThat(result).isInstanceOf(LoginStartResult.Unavailable.class);
    verifyNoInteractions(discoveryClient);
  }

  @Test
  void initiateGoogleLogin_discoveryFailure_returnsUnavailable() {
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            "google", "https://accounts.google.com"))
        .thenReturn(
            new OauthProviderResolution.Resolved(googleProvider(uuidGenerator.nextEntityId())));
    when(discoveryClient.discover(ISSUER_URI))
        .thenReturn(new OidcDiscoveryResult.Failed("network timeout"));

    var result = configuredService().initiateGoogleLogin();

    assertThat(result).isInstanceOf(LoginStartResult.Unavailable.class);
  }

  @Test
  void initiateGoogleLogin_configured_persistsHandshakeWithBindingHashAndBuildsRedirect() {
    var httpSettings =
        new AuthHttpSettings(
            URI.create("https://skein.example.com/"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var providerId = uuidGenerator.nextEntityId();
    var state = "state_token_1234567890123456789012345678901";
    var nonce = "nonce_token_1234567890123456789012345678901";
    var pkceVerifier = "verifier_token_1234567890123456789012345678";
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            "google", "https://accounts.google.com"))
        .thenReturn(new OauthProviderResolution.Resolved(googleProvider(providerId)));
    when(discoveryClient.discover(ISSUER_URI)).thenReturn(new OidcDiscoveryResult.Found(METADATA));
    when(tokenGenerator.nextToken()).thenReturn(state, BINDING_TOKEN, nonce, pkceVerifier);

    var result = createService(configuredSettings(), httpSettings).initiateGoogleLogin();

    assertThat(result).isInstanceOf(LoginStartResult.Redirect.class);
    var redirect = (LoginStartResult.Redirect) result;
    assertThat(redirect.browserBindingToken()).isEqualTo(BINDING_TOKEN);
    assertThat(redirect.browserBindingTtl()).isEqualTo(Duration.ofMinutes(10));
    var query = UriComponentsBuilder.fromUri(redirect.authorizationUri()).build().getQueryParams();
    assertThat(query.getFirst("response_type")).isEqualTo("code");
    assertThat(query.getFirst("scope")).isEqualTo("openid%20email%20profile");
    assertThat(query.getFirst("client_id")).isEqualTo("client-id");
    assertThat(query.getFirst("redirect_uri"))
        .isEqualTo("https://skein.example.com/api/auth/callback/google");
    assertThat(query.getFirst("state")).isEqualTo(state);
    assertThat(query.getFirst("nonce")).isEqualTo(nonce);
    assertThat(query.getFirst("code_challenge"))
        .isEqualTo(TokenDigests.pkceS256Challenge(pkceVerifier));
    assertThat(query.getFirst("code_challenge_method")).isEqualTo("S256");

    verify(adminAuthRepository)
        .saveAuthorizationRequest(
            eq(TokenDigests.sha256(state)),
            eq(bindingHash),
            eq(providerId),
            eq(nonce),
            eq(pkceVerifier),
            eq("https://skein.example.com/api/auth/callback/google"),
            eq(NOW),
            eq(NOW.plus(Duration.ofMinutes(10))));
  }

  @Test
  void completeGoogleCallback_unconfigured_returnsUnavailableBeforeTx1() {
    var result =
        createService(unconfiguredSettings(), defaultHttpSettings())
            .completeGoogleCallback("c", "s", BINDING_TOKEN, null, null);

    assertThat(result).isInstanceOf(CallbackResult.Unavailable.class);
    verifyNoInteractions(adminAuthRepository, discoveryClient, googleOidcClient, idTokenVerifier);
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "NULL",
      value = {
        "c, NULL, access_denied, NULL",
        "c, NULL, NULL, user cancelled",
        "NULL, s, NULL, NULL",
        "'  ', s, NULL, NULL",
        "c, NULL, NULL, NULL",
        "c, '  ', NULL, NULL"
      })
  void completeGoogleCallback_invalidQueryParams_returnsBadRequestBeforeTx1(
      @Nullable String code,
      @Nullable String state,
      @Nullable String error,
      @Nullable String errorDescription) {
    var service = createService(configuredSettings(), defaultHttpSettings());

    var result =
        service.completeGoogleCallback(code, state, BINDING_TOKEN, error, errorDescription);

    assertThat(result).isInstanceOf(CallbackResult.BadRequest.class);
    assertThat(((CallbackResult.BadRequest) result).clearOauthStateCookie()).isFalse();
    verifyNoInteractions(adminAuthRepository, discoveryClient, googleOidcClient, idTokenVerifier);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   "})
  void completeGoogleCallback_missingOrBlankBindingCookie_returnsUnauthorizedBeforeTx1(
      @Nullable String rawBindingToken) {
    var service = createService(configuredSettings(), defaultHttpSettings());

    var result = service.completeGoogleCallback("code-1", "state-1", rawBindingToken, null, null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.Unauthorized("Missing authentication correlation cookie", false));
    verifyNoInteractions(adminAuthRepository, discoveryClient, googleOidcClient, idTokenVerifier);
  }

  @Test
  void completeGoogleCallback_unknownOrMismatchedHandshake_returnsUnauthorizedWithoutTx2() {
    var service = createService(configuredSettings(), defaultHttpSettings());
    when(adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256("state-1"), bindingHash, NOW))
        .thenReturn(Optional.empty());

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.Unauthorized("Invalid or expired authentication state", false));
    verify(adminAuthRepository, never()).provisionOrResolveOidcUserAndCreateSession(any());
  }

  @Test
  void completeGoogleCallback_discoveryFailure_returnsUnavailableWithoutTx2() {
    var service = createService(configuredSettings(), defaultHttpSettings());
    var handshake = validHandshake(uuidGenerator.nextEntityId());
    when(adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256("state-1"), bindingHash, NOW))
        .thenReturn(Optional.of(handshake));
    when(discoveryClient.discover(ISSUER_URI))
        .thenReturn(new OidcDiscoveryResult.Failed("discovery down"));

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.Unavailable("Google OIDC discovery is currently unavailable", true));
    verify(adminAuthRepository, never()).provisionOrResolveOidcUserAndCreateSession(any());
  }

  @Test
  void completeGoogleCallback_tokenExchangeFailed_returnsUnauthorizedWithoutTx2() {
    var service = createService(configuredSettings(), defaultHttpSettings());
    var handshake = validHandshake(uuidGenerator.nextEntityId());
    stubHandshakeAndDiscovery(handshake);
    when(googleOidcClient.exchangeAuthorizationCode(
            METADATA.tokenEndpoint(),
            "code-1",
            handshake.pkceCodeVerifier(),
            handshake.redirectUri()))
        .thenReturn(new OidcTokenExchangeResult.Failed("invalid_grant"));

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result).isEqualTo(new CallbackResult.Unauthorized("invalid_grant", true));
    verify(adminAuthRepository, never()).provisionOrResolveOidcUserAndCreateSession(any());
  }

  @Test
  void completeGoogleCallback_tokenExchangeUnavailable_returnsUnavailableWithoutTx2() {
    var service = createService(configuredSettings(), defaultHttpSettings());
    var handshake = validHandshake(uuidGenerator.nextEntityId());
    stubHandshakeAndDiscovery(handshake);
    when(googleOidcClient.exchangeAuthorizationCode(
            METADATA.tokenEndpoint(),
            "code-1",
            handshake.pkceCodeVerifier(),
            handshake.redirectUri()))
        .thenReturn(new OidcTokenExchangeResult.Unavailable("upstream 503"));

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result).isEqualTo(new CallbackResult.Unavailable("upstream 503", true));
    verify(adminAuthRepository, never()).provisionOrResolveOidcUserAndCreateSession(any());
  }

  @Test
  void completeGoogleCallback_idTokenRejected_returnsUnauthorizedWithoutTx2() {
    var service = createService(configuredSettings(), defaultHttpSettings());
    var handshake = validHandshake(uuidGenerator.nextEntityId());
    stubHandshakeDiscoveryAndExchange(handshake);
    when(idTokenVerifier.verify("id-token-jwt", METADATA.jwksUri(), "nonce-1"))
        .thenReturn(new IdTokenVerificationResult.Rejected("bad nonce"));

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result).isEqualTo(new CallbackResult.Unauthorized("bad nonce", true));
    verify(adminAuthRepository, never()).provisionOrResolveOidcUserAndCreateSession(any());
  }

  @Test
  void completeGoogleCallback_idTokenVerificationUnavailable_returnsUnavailableWithoutTx2() {
    var service = createService(configuredSettings(), defaultHttpSettings());
    var handshake = validHandshake(uuidGenerator.nextEntityId());
    stubHandshakeDiscoveryAndExchange(handshake);
    when(idTokenVerifier.verify("id-token-jwt", METADATA.jwksUri(), "nonce-1"))
        .thenReturn(new IdTokenVerificationResult.Unavailable("jwks unreachable"));

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result).isEqualTo(new CallbackResult.Unavailable("jwks unreachable", true));
    verify(adminAuthRepository, never()).provisionOrResolveOidcUserAndCreateSession(any());
  }

  @Test
  void completeGoogleCallback_validFlow_executesTx1ThenHttpThenTx2AndMintsSession() {
    var providerId = uuidGenerator.nextEntityId();
    var handshake = validHandshake(providerId);
    var rawSessionToken = "fresh-raw-session-token-1234567890";
    stubHandshakeDiscoveryAndExchange(handshake);
    when(idTokenVerifier.verify("id-token-jwt", METADATA.jwksUri(), "nonce-1"))
        .thenReturn(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("sub-1", "alice@example.com", "Alice")));
    when(tokenGenerator.nextToken()).thenReturn(rawSessionToken);
    when(adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenReturn(new OidcProvisionOutcome.Provisioned(uuidGenerator.nextUserId()));

    var result =
        configuredService().completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result)
        .isEqualTo(new CallbackResult.Authenticated(rawSessionToken, Duration.ofHours(24)));
    assertCallbackOrderAndProvisionRequest(
        TokenDigests.sha256("state-1"), handshake, providerId, rawSessionToken);
  }

  private void stubHandshakeAndDiscovery(OauthAuthorizationRequestRecord handshake) {
    when(adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256("state-1"), bindingHash, NOW))
        .thenReturn(Optional.of(handshake));
    when(discoveryClient.discover(ISSUER_URI)).thenReturn(new OidcDiscoveryResult.Found(METADATA));
  }

  private void stubHandshakeDiscoveryAndExchange(OauthAuthorizationRequestRecord handshake) {
    stubHandshakeAndDiscovery(handshake);
    when(googleOidcClient.exchangeAuthorizationCode(
            METADATA.tokenEndpoint(),
            "code-1",
            handshake.pkceCodeVerifier(),
            handshake.redirectUri()))
        .thenReturn(new OidcTokenExchangeResult.Exchanged("id-token-jwt"));
  }

  private void assertCallbackOrderAndProvisionRequest(
      byte[] stateHash,
      OauthAuthorizationRequestRecord handshake,
      EntityId providerId,
      String rawSessionToken) {
    var order = inOrder(adminAuthRepository, discoveryClient, googleOidcClient, idTokenVerifier);
    order.verify(adminAuthRepository).consumeAuthorizationRequest(stateHash, bindingHash, NOW);
    order.verify(discoveryClient).discover(ISSUER_URI);
    order
        .verify(googleOidcClient)
        .exchangeAuthorizationCode(
            METADATA.tokenEndpoint(),
            "code-1",
            handshake.pkceCodeVerifier(),
            handshake.redirectUri());
    order.verify(idTokenVerifier).verify("id-token-jwt", METADATA.jwksUri(), "nonce-1");
    var requestCaptor = ArgumentCaptor.forClass(OidcProvisionRequest.class);
    order
        .verify(adminAuthRepository)
        .provisionOrResolveOidcUserAndCreateSession(requestCaptor.capture());

    var captured = requestCaptor.getValue();
    assertThat(captured.providerId()).isEqualTo(providerId);
    assertThat(captured.subject()).isEqualTo("sub-1");
    assertThat(captured.email()).isEqualTo("alice@example.com");
    assertThat(captured.displayName()).isEqualTo("Alice");
    assertThat(captured.sessionTokenHashBytes()).isEqualTo(TokenDigests.sha256(rawSessionToken));
    assertThat(captured.createdAt()).isEqualTo(NOW);
    assertThat(captured.sessionExpiresAt()).isEqualTo(NOW.plus(Duration.ofHours(24)));
  }

  private static OauthAuthorizationRequestRecord validHandshake(EntityId providerId) {
    return new OauthAuthorizationRequestRecord(
        providerId,
        "nonce-1",
        "pkce-verifier-1234567890123456789012345678901",
        "http://localhost:8080/api/auth/callback/google",
        NOW.plusSeconds(300));
  }

  private AuthService configuredService() {
    return createService(configuredSettings(), defaultHttpSettings());
  }

  private AuthService createService(
      GoogleOidcSettings oidcSettings, AuthHttpSettings httpSettings) {
    return DefaultAuthService.create(
        oidcSettings,
        httpSettings,
        discoveryClient,
        googleOidcClient,
        idTokenVerifier,
        adminAuthRepository,
        userAccountRepository,
        tokenGenerator,
        FIXED_CLOCK);
  }

  private static GoogleOidcSettings configuredSettings() {
    return new GoogleOidcSettings(
        "client-id",
        "client-secret",
        ISSUER_URI,
        Duration.ofMinutes(10),
        Duration.ofSeconds(5),
        Duration.ofSeconds(5));
  }

  private static GoogleOidcSettings unconfiguredSettings() {
    return new GoogleOidcSettings(
        "", "", ISSUER_URI, Duration.ofMinutes(10), Duration.ofSeconds(5), Duration.ofSeconds(5));
  }

  private static AuthHttpSettings defaultHttpSettings() {
    return new AuthHttpSettings(
        URI.create("http://localhost:8080"),
        "tayt_session",
        Duration.ofHours(24),
        "tayt_oauth_state");
  }

  private static OauthProviderRecord googleProvider(EntityId id) {
    return new OauthProviderRecord(id, "google", "https://accounts.google.com", "Google", true);
  }
}
