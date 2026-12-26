package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.server.auth.OidcTestServerSupport.MutableClock;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(MockitoExtension.class)
final class AuthServiceSecurityTest {
  private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");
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
  void initiateGoogleLogin_withinProviderCacheTtl_reusesCachedProvider() {
    var clock = new MutableClock(NOW);
    stubSuccessfulLoginFlow();
    var service = createService(configuredSettings(), clock);

    var first = service.initiateGoogleLogin();
    var second = service.initiateGoogleLogin();

    assertThat(first).isInstanceOf(LoginStartResult.Redirect.class);
    assertThat(second).isInstanceOf(LoginStartResult.Redirect.class);
    verify(adminAuthRepository, times(1))
        .resolveEnabledProviderForIssuer("google", "https://accounts.google.com");
  }

  @Test
  void initiateGoogleLogin_afterProviderCacheTtlExpires_refreshesProvider() {
    var clock = new MutableClock(NOW);
    stubSuccessfulLoginFlow();
    var service = createService(configuredSettings(), clock);
    service.initiateGoogleLogin();

    clock.advance(DefaultAuthService.PROVIDER_CACHE_TTL.plusSeconds(1));
    var refreshed = service.initiateGoogleLogin();

    assertThat(refreshed).isInstanceOf(LoginStartResult.Redirect.class);
    verify(adminAuthRepository, times(2))
        .resolveEnabledProviderForIssuer("google", "https://accounts.google.com");
  }

  @Test
  void initiateGoogleLogin_issuerMismatch_failsClosedWithoutCaching() {
    var clock = new MutableClock(NOW);
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            "google", "https://accounts.google.com"))
        .thenReturn(
            new OauthProviderResolution.IssuerMismatch(
                "https://old.issuer.example", "https://accounts.google.com"));
    var service = createService(configuredSettings(), clock);

    var first = service.initiateGoogleLogin();
    var second = service.initiateGoogleLogin();

    assertThat(first)
        .isEqualTo(new LoginStartResult.Unavailable("Google sign-in provider is unavailable"));
    assertThat(second)
        .isEqualTo(new LoginStartResult.Unavailable("Google sign-in provider is unavailable"));
    verify(adminAuthRepository, times(2))
        .resolveEnabledProviderForIssuer("google", "https://accounts.google.com");
    verifyNoInteractions(discoveryClient, googleOidcClient, idTokenVerifier);
  }

  @Test
  void initiateGoogleLogin_repositoryDataAccessException_propagatesWithoutCaching() {
    var clock = new MutableClock(NOW);
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            "google", "https://accounts.google.com"))
        .thenThrow(new DataAccessResourceFailureException("db down"));
    var service = createService(configuredSettings(), clock);

    assertThatThrownBy(service::initiateGoogleLogin)
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThatThrownBy(service::initiateGoogleLogin)
        .isInstanceOf(DataAccessResourceFailureException.class);
    verify(adminAuthRepository, times(2))
        .resolveEnabledProviderForIssuer("google", "https://accounts.google.com");
  }

  @Test
  void completeGoogleCallback_existingEmailUnlinkedSubject_returnsConflictAndClearsCookie() {
    var clock = new MutableClock(NOW);
    var providerId = uuidGenerator.nextEntityId();
    when(adminAuthRepository.consumeAuthorizationRequest(
            eq(TokenDigests.sha256("state-1")), eq(bindingHash), eq(NOW)))
        .thenReturn(Optional.of(validHandshake(providerId)));
    when(discoveryClient.discover(ISSUER_URI)).thenReturn(new OidcDiscoveryResult.Found(METADATA));
    when(googleOidcClient.exchangeAuthorizationCode(any(), any(), any(), any()))
        .thenReturn(new OidcTokenExchangeResult.Exchanged("id-token-value"));
    when(idTokenVerifier.verify("id-token-value", METADATA.jwksUri(), "nonce-1"))
        .thenReturn(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("new-sub", "ada@example.com", "Ada Lovelace")));
    when(tokenGenerator.nextToken()).thenReturn("raw-session-token");
    when(adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenReturn(new OidcProvisionOutcome.EmailAlreadyRegistered());
    var service = createService(configuredSettings(), clock);

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.Conflict("An account with this email address already exists", true));
  }

  @Test
  void completeGoogleCallback_unconfigured_returnsUnavailableWithoutClearingCookie() {
    var unconfigured =
        new GoogleOidcSettings(
            "",
            "",
            ISSUER_URI,
            Duration.ofMinutes(10),
            Duration.ofSeconds(5),
            Duration.ofSeconds(5));
    var service = createService(unconfigured, new MutableClock(NOW));

    var result = service.completeGoogleCallback("code-1", "state-1", BINDING_TOKEN, null, null);

    assertThat(result)
        .isEqualTo(new CallbackResult.Unavailable("Google sign-in is not configured", false));
    verifyNoInteractions(adminAuthRepository);
  }

  @ParameterizedTest
  @MethodSource("oversizedCallbackParameters")
  void completeGoogleCallback_oversizedParams_returnsBadRequestWithoutClearingCookie(
      @Nullable String code,
      @Nullable String state,
      @Nullable String error,
      @Nullable String errorDescription) {
    var service = createService(configuredSettings(), new MutableClock(NOW));

    var result =
        service.completeGoogleCallback(code, state, BINDING_TOKEN, error, errorDescription);

    assertThat(result)
        .isEqualTo(new CallbackResult.BadRequest("Invalid OAuth callback parameters", false));
    verifyNoInteractions(adminAuthRepository);
  }

  static Stream<Arguments> oversizedCallbackParameters() {
    return Stream.of(
        Arguments.of("a".repeat(2049), "state-1", null, null),
        Arguments.of("code-1", "s".repeat(513), null, null),
        Arguments.of(null, "state-1", "e".repeat(129), null),
        Arguments.of(null, "state-1", "access_denied", "d".repeat(1025)));
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "NULL",
      value = {"NULL, binding_token_12345678901234567890123456789", "state-1, NULL"})
  void completeGoogleCallback_upstreamErrorMissingStateOrCookie_doesNotClearCookie(
      @Nullable String state, @Nullable String rawBindingToken) {
    var service = createService(configuredSettings(), new MutableClock(NOW));

    var result =
        service.completeGoogleCallback(null, state, rawBindingToken, "access_denied", null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.BadRequest("Google authentication was cancelled or failed", false));
    verifyNoInteractions(adminAuthRepository);
  }

  @Test
  void completeGoogleCallback_upstreamErrorUnknownHandshake_doesNotClearCookie() {
    var service = createService(configuredSettings(), new MutableClock(NOW));
    when(adminAuthRepository.consumeAuthorizationRequest(
            eq(TokenDigests.sha256("unknown-state")), eq(bindingHash), eq(NOW)))
        .thenReturn(Optional.empty());

    var result =
        service.completeGoogleCallback(null, "unknown-state", BINDING_TOKEN, "access_denied", null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.BadRequest("Google authentication was cancelled or failed", false));
  }

  @Test
  void completeGoogleCallback_upstreamErrorConsumedHandshake_clearsCookie() {
    var providerId = uuidGenerator.nextEntityId();
    var service = createService(configuredSettings(), new MutableClock(NOW));
    when(adminAuthRepository.consumeAuthorizationRequest(
            eq(TokenDigests.sha256("known-state")), eq(bindingHash), eq(NOW)))
        .thenReturn(Optional.of(validHandshake(providerId)));

    var result =
        service.completeGoogleCallback(null, "known-state", BINDING_TOKEN, "access_denied", null);

    assertThat(result)
        .isEqualTo(
            new CallbackResult.BadRequest("Google authentication was cancelled or failed", true));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   "})
  void logout_nullOrBlankToken_skipsDatabase(@Nullable String rawToken) {
    createService(configuredSettings(), new MutableClock(NOW)).logout(rawToken);

    verifyNoInteractions(adminAuthRepository);
  }

  @Test
  void logout_presentToken_deletesHashedSession() {
    when(adminAuthRepository.deleteSession(TokenDigests.sha256("raw-session-token")))
        .thenReturn(true);

    createService(configuredSettings(), new MutableClock(NOW)).logout("raw-session-token");

    verify(adminAuthRepository).deleteSession(TokenDigests.sha256("raw-session-token"));
  }

  private void stubSuccessfulLoginFlow() {
    var providerId = uuidGenerator.nextEntityId();
    var provider =
        new OauthProviderRecord(
            providerId, "google", "https://accounts.google.com", "Google", true);
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            "google", "https://accounts.google.com"))
        .thenReturn(new OauthProviderResolution.Resolved(provider));
    when(discoveryClient.discover(ISSUER_URI)).thenReturn(new OidcDiscoveryResult.Found(METADATA));
    when(tokenGenerator.nextToken())
        .thenReturn(
            "state-1",
            "bind-1",
            "nonce-1",
            "pkce-verifier-1-123456789012345678901234567",
            "state-2",
            "bind-2",
            "nonce-2",
            "pkce-verifier-2-123456789012345678901234567");
  }

  private static OauthAuthorizationRequestRecord validHandshake(EntityId providerId) {
    return new OauthAuthorizationRequestRecord(
        providerId,
        "nonce-1",
        "pkce-verifier-1234567890123456789012345678901",
        "http://localhost:8080/api/auth/callback/google",
        NOW.plusSeconds(300));
  }

  private DefaultAuthService createService(GoogleOidcSettings oidcSettings, MutableClock clock) {
    var httpSettings =
        new AuthHttpSettings(
            URI.create("http://localhost:8080"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    return DefaultAuthService.create(
        oidcSettings,
        httpSettings,
        discoveryClient,
        googleOidcClient,
        idTokenVerifier,
        adminAuthRepository,
        userAccountRepository,
        tokenGenerator,
        clock,
        clock);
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
}
