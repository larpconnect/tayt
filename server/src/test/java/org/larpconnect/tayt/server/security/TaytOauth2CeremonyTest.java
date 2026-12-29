package org.larpconnect.tayt.server.security;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.github.benmanes.caffeine.cache.Ticker;
import com.google.common.collect.ImmutableList;
import jakarta.servlet.FilterChain;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcDiscoveryResult;
import org.larpconnect.tayt.server.auth.OidcJwksUnavailableException;
import org.larpconnect.tayt.server.auth.OidcProviderMetadata;
import org.larpconnect.tayt.server.auth.OidcTokenExchangeResult;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;

@ExtendWith(MockitoExtension.class)
final class TaytOauth2CeremonyTest {
  private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final String PKCE_VERIFIER = "v".repeat(43);
  private static final URI ISSUER = URI.create("https://accounts.google.com");
  private static final OidcProviderMetadata METADATA =
      new OidcProviderMetadata(
          ISSUER.toString(),
          URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
          URI.create("https://oauth2.googleapis.com/token"),
          URI.create("https://www.googleapis.com/oauth2/v3/certs"));
  private static final GoogleOidcSettings CONFIGURED =
      new GoogleOidcSettings(
          "client-id",
          "client-secret",
          ISSUER,
          Duration.ofMinutes(10),
          Duration.ofSeconds(5),
          Duration.ofSeconds(5));
  private static final GoogleOidcSettings UNCONFIGURED =
      new GoogleOidcSettings(
          "", "", ISSUER, Duration.ofMinutes(10), Duration.ofSeconds(5), Duration.ofSeconds(5));
  private static final AuthHttpSettings HTTP_SETTINGS =
      new AuthHttpSettings(
          URI.create("https://tayt.example"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final SessionCookieSupport cookieSupport = SessionCookieSupport.create(HTTP_SETTINGS);
  @Mock private AdminAuthRepository adminAuthRepository;
  @Mock private OidcDiscoveryClient discoveryClient;
  @Mock private GoogleOidcClient googleOidcClient;
  @Mock private OpaqueTokenGenerator tokenGenerator;

  @Test
  void googleLoginInitiator_validAndUnconfigured_cachesProviderOrFailsClosed() {
    var ticker = new FakeTicker();
    var providerId = uuidGenerator.nextEntityId();
    when(adminAuthRepository.resolveEnabledProviderForIssuer("google", ISSUER.toString()))
        .thenReturn(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(providerId, "google", ISSUER.toString(), "Google", true)));
    when(discoveryClient.discover(ISSUER)).thenReturn(new OidcDiscoveryResult.Found(METADATA));

    var bulkhead = AdminAuthBulkhead.create(adminAuthRepository);
    var initiator =
        DefaultGoogleLoginInitiator.create(CONFIGURED, bulkhead, discoveryClient, ticker);
    assertThat(initiator.prepareLogin())
        .isEqualTo(new GoogleLoginPreparation.Prepared(providerId, METADATA));
    assertThat(initiator.prepareCallback())
        .isEqualTo(new GoogleLoginPreparation.Prepared(providerId, METADATA));
    verify(adminAuthRepository, times(1)).resolveEnabledProviderForIssuer(any(), any());

    ticker.advance(Duration.ofMinutes(6));
    assertThat(initiator.prepareLogin())
        .isEqualTo(new GoogleLoginPreparation.Prepared(providerId, METADATA));
    verify(adminAuthRepository, times(2)).resolveEnabledProviderForIssuer(any(), any());

    var unconfigured =
        DefaultGoogleLoginInitiator.create(UNCONFIGURED, bulkhead, discoveryClient, ticker);
    assertThat(unconfigured.prepareLogin()).isInstanceOf(GoogleLoginPreparation.Unavailable.class);
  }

  @Test
  void googleLoginInitiator_mismatchUnavailableAndErrors_areNotCached() {
    var ticker = new FakeTicker();
    when(adminAuthRepository.resolveEnabledProviderForIssuer("google", ISSUER.toString()))
        .thenReturn(new OauthProviderResolution.IssuerMismatch("https://other", ISSUER.toString()))
        .thenReturn(new OauthProviderResolution.Unavailable())
        .thenThrow(new DataAccessResourceFailureException("db down"));
    var bulkhead = AdminAuthBulkhead.create(adminAuthRepository);
    var initiator =
        DefaultGoogleLoginInitiator.create(CONFIGURED, bulkhead, discoveryClient, ticker);

    assertThat(initiator.prepareLogin()).isInstanceOf(GoogleLoginPreparation.Unavailable.class);
    assertThat(initiator.prepareLogin()).isInstanceOf(GoogleLoginPreparation.Unavailable.class);
    assertThatThrownBy(initiator::prepareLogin)
        .isInstanceOf(DataAccessResourceFailureException.class);
    verify(adminAuthRepository, times(3)).resolveEnabledProviderForIssuer(any(), any());

    var providerId = uuidGenerator.nextEntityId();
    reset(adminAuthRepository);
    when(adminAuthRepository.resolveEnabledProviderForIssuer("google", ISSUER.toString()))
        .thenReturn(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(providerId, "google", ISSUER.toString(), "Google", true)));
    when(discoveryClient.discover(ISSUER)).thenReturn(new OidcDiscoveryResult.Failed("timeout"));
    var discoveryFailInitiator =
        DefaultGoogleLoginInitiator.create(CONFIGURED, bulkhead, discoveryClient, ticker);
    assertThat(discoveryFailInitiator.prepareLogin())
        .isEqualTo(new GoogleLoginPreparation.Unavailable("timeout"));
  }

  @Test
  void resolver_encodedMatrixAndInvalidPaths_normalizesOrReturnsNull() {
    var rawNonce = "n".repeat(43);
    when(tokenGenerator.nextToken()).thenReturn(rawNonce, PKCE_VERIFIER, "state-1");
    var resolver =
        TaytOauth2AuthorizationRequestResolver.create(CONFIGURED, HTTP_SETTINGS, tokenGenerator);
    var providerId = uuidGenerator.nextEntityId();

    var matrixReq = new MockHttpServletRequest("GET", "/api/auth/login;jsessionid=1/google");
    matrixReq.setAttribute(
        SecurityRequestAttributes.PREPARED_GOOGLE_LOGIN,
        new GoogleLoginPreparation.Prepared(providerId, METADATA));
    assertThat(resolver.resolve(matrixReq)).isNotNull();
    assertThat(resolver.resolve(new MockHttpServletRequest("GET", "/api/auth/%ZZ/google")))
        .isNull();
    assertThat(resolver.resolve(new MockHttpServletRequest("POST", "/api/auth/login/google")))
        .isNull();
    assertThat(resolver.resolve(new MockHttpServletRequest("GET", "/api/auth/login/google"), "x"))
        .isNull();
    assertThat(resolver.resolve(new MockHttpServletRequest("GET", "/api/auth/login/google")))
        .isNull();
  }

  @Test
  void authorizationRequestRepository_tx1AndMalformedHost_rejectsBeforeConsuming() {
    var rawNonce = "n".repeat(43);
    when(tokenGenerator.nextToken()).thenReturn(rawNonce, PKCE_VERIFIER, "state-1", "binding-1");
    var resolver =
        TaytOauth2AuthorizationRequestResolver.create(CONFIGURED, HTTP_SETTINGS, tokenGenerator);
    var providerId = uuidGenerator.nextEntityId();
    var loginReq = new MockHttpServletRequest("GET", "/api/auth/login/google");
    loginReq.setAttribute(
        SecurityRequestAttributes.PREPARED_GOOGLE_LOGIN,
        new GoogleLoginPreparation.Prepared(providerId, METADATA));
    var authReq = requireNonNull(resolver.resolve(loginReq));
    var bulkhead = AdminAuthBulkhead.create(adminAuthRepository);
    var repo =
        DatabaseAuthorizationRequestRepository.create(
            bulkhead, CONFIGURED, HTTP_SETTINGS, cookieSupport, tokenGenerator, FIXED_CLOCK);
    var loginRes = new MockHttpServletResponse();
    repo.saveAuthorizationRequest(null, loginReq, loginRes);
    repo.saveAuthorizationRequest(authReq, loginReq, loginRes);
    assertThat(loginRes.getHeader(HttpHeaders.SET_COOKIE))
        .contains("__Secure-tayt_oauth_state=binding-1", "Secure", "HttpOnly");
    assertThat(repo.loadAuthorizationRequest(loginReq)).isNull();

    reset(adminAuthRepository);
    var badHostReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    badHostReq.setServerName("bad host with spaces");
    badHostReq.setParameter("state", "state-1");
    badHostReq.addHeader(HttpHeaders.COOKIE, "__Secure-tayt_oauth_state=binding-1");
    assertThatThrownBy(
            () -> repo.removeAuthorizationRequest(badHostReq, new MockHttpServletResponse()))
        .isInstanceOf(TaytOauth2ProblemException.class)
        .satisfies(ex ->
            assertThat(((TaytOauth2ProblemException) ex).status())
                .isEqualTo(HttpStatus.BAD_REQUEST));
    verifyNoInteractions(adminAuthRepository);

    var badRedirect =
        new OauthAuthorizationRequestRecord(
            providerId, rawNonce, PKCE_VERIFIER, "https://evil.example/cb", NOW.plusSeconds(60));
    when(adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256("state-1"), TokenDigests.sha256("binding-1"), NOW))
        .thenReturn(Optional.of(badRedirect));
    var cbReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    cbReq.setParameter("state", "state-1");
    cbReq.addHeader(HttpHeaders.COOKIE, "__Secure-tayt_oauth_state=binding-1");
    assertThatThrownBy(() -> repo.removeAuthorizationRequest(cbReq, new MockHttpServletResponse()))
        .isInstanceOf(TaytOauth2ProblemException.class);
    assertThat(cbReq.getAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE)).isEqualTo(true);
  }

  @Test
  void lazyClientRepoAndTokenClient_successAndErrorOutcomes_mapExpectedResults() {
    var providerId = uuidGenerator.nextEntityId();
    var initiator = mock(GoogleLoginInitiator.class);
    when(initiator.prepareCallback())
        .thenReturn(new GoogleLoginPreparation.Prepared(providerId, METADATA))
        .thenReturn(new GoogleLoginPreparation.Unavailable("down"));
    var clientRepo =
        LazyGoogleClientRegistrationRepository.create(CONFIGURED, HTTP_SETTINGS, initiator);

    assertThat(clientRepo.findByRegistrationId("other")).isNull();
    var reg = requireNonNull(clientRepo.findByRegistrationId("google"));
    assertThatThrownBy(() -> clientRepo.findByRegistrationId("google"))
        .isInstanceOf(TaytOauth2ProblemException.class);

    var tokenClient = TaytOauth2AccessTokenResponseClient.create(googleOidcClient);
    var grant = buildGrantRequest(reg, "code-1");
    when(googleOidcClient.exchangeAuthorizationCode(any(), eq("code-1"), eq(PKCE_VERIFIER), any()))
        .thenReturn(new OidcTokenExchangeResult.Exchanged("jwt-val"))
        .thenReturn(new OidcTokenExchangeResult.Failed("bad code"))
        .thenReturn(new OidcTokenExchangeResult.Unavailable("503"));
    assertThat(tokenClient.getTokenResponse(grant).getAdditionalParameters())
        .containsEntry(OidcParameterNames.ID_TOKEN, "jwt-val");
    assertThatThrownBy(() -> tokenClient.getTokenResponse(grant))
        .isInstanceOf(TaytOauth2ProblemException.class);
    assertThatThrownBy(() -> tokenClient.getTokenResponse(grant))
        .isInstanceOf(TaytOauth2ProblemException.class);
  }

  @Test
  void oidcUserService_validConflictAndUnverifiedEmail_stampsFactorOrThrows() {
    var providerId = uuidGenerator.nextEntityId();
    var initiator = mock(GoogleLoginInitiator.class);
    when(initiator.prepareCallback())
        .thenReturn(new GoogleLoginPreparation.Prepared(providerId, METADATA));
    var reg =
        requireNonNull(
            LazyGoogleClientRegistrationRepository.create(CONFIGURED, HTTP_SETTINGS, initiator)
                .findByRegistrationId("google"));
    var bulkhead = AdminAuthBulkhead.create(adminAuthRepository);
    var bootstrapSettings =
        AdminBootstrapSettings.fromRawEmails(ImmutableList.of("ADA@example.com"));
    var userService =
        TaytOidcUserService.create(
            bulkhead, HTTP_SETTINGS, bootstrapSettings, tokenGenerator, FIXED_CLOCK);
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    when(tokenGenerator.nextToken()).thenReturn("raw-sess-1", "raw-sess-2");
    when(adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenReturn(new OidcProvisionOutcome.Provisioned(userId, publicId, true))
        .thenReturn(new OidcProvisionOutcome.EmailAlreadyRegistered());
    var idToken = validIdToken(true);
    var oidcUser =
        (TaytOidcUser) userService.loadUser(new OidcUserRequest(reg, dummyAccessToken(), idToken));
    assertThat(oidcUser.getName()).isEqualTo(publicId.value().toString());
    assertThat(oidcUser.getUserInfo()).isNull();
    assertThat(oidcUser.getAttributes()).containsEntry("sub", "sub-1");
    assertThat(oidcUser.getAuthorities())
        .anySatisfy(a -> {
          assertThat(a).isInstanceOf(FactorGrantedAuthority.class);
          assertThat(((FactorGrantedAuthority) a).getIssuedAt()).isEqualTo(NOW);
        });
    assertThatThrownBy(
            () -> userService.loadUser(new OidcUserRequest(reg, dummyAccessToken(), idToken)))
        .isInstanceOf(TaytOauth2ProblemException.class)
        .satisfies(ex ->
            assertThat(((TaytOauth2ProblemException) ex).status()).isEqualTo(HttpStatus.CONFLICT));
    assertThatThrownBy(() ->
            userService.loadUser(new OidcUserRequest(reg, dummyAccessToken(), validIdToken(false))))
        .isInstanceOf(TaytOauth2ProblemException.class)
        .satisfies(ex ->
            assertThat(((TaytOauth2ProblemException) ex).status())
                .isEqualTo(HttpStatus.UNAUTHORIZED));
  }

  @Test
  void failureHandler_errorClassificationAndConflict_mapsStatusesAndClearsConsumedState()
      throws Exception {
    var jwksEx =
        new OAuth2AuthenticationException(
            new OAuth2Error("invalid_id_token"),
            "jwks",
            new OidcJwksUnavailableException("down", new RuntimeException("io")));
    assertThat(TaytOauth2AuthenticationFailureHandler.classifyFailure(jwksEx).status())
        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(
            TaytOauth2AuthenticationFailureHandler.classifyFailure(
                    new OAuth2AuthenticationException(
                        new OAuth2Error(OAuth2ErrorCodes.INVALID_REQUEST)))
                .status())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(
            TaytOauth2AuthenticationFailureHandler.classifyFailure(
                    new BadCredentialsException("other"))
                .status())
        .isEqualTo(HttpStatus.UNAUTHORIZED);

    var failReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    failReq.setAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE, true);
    var failRes = new MockHttpServletResponse();
    TaytOauth2AuthenticationFailureHandler.create(cookieSupport)
        .onAuthenticationFailure(failReq, failRes, TaytOauth2ProblemException.conflict("conflict"));
    assertThat(failRes.getStatus()).isEqualTo(409);
    assertThat(failRes.getHeader(HttpHeaders.SET_COOKIE))
        .contains("__Secure-tayt_oauth_state=", "Max-Age=0");
  }

  @Test
  void successHandler_invalidPrincipalAndSupersededSession_guardsAndRevokesBestEffort()
      throws Exception {
    var bulkhead = AdminAuthBulkhead.create(adminAuthRepository);
    var successHandler =
        TaytOauth2AuthenticationSuccessHandler.create(bulkhead, HTTP_SETTINGS, cookieSupport);
    assertThatThrownBy(() ->
            successHandler.onAuthenticationSuccess(
                new MockHttpServletRequest(),
                new MockHttpServletResponse(),
                new TestingAuthenticationToken("wrong", null)))
        .isInstanceOf(IllegalStateException.class);

    when(adminAuthRepository.deleteSession(TokenDigests.sha256("prior-tok")))
        .thenThrow(new DataAccessResourceFailureException("db blip"));
    var principal =
        new TaytAuthenticatedPrincipal(
            uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    var oidcUser =
        TaytOidcUser.create(principal, "new-tok", ImmutableList.of(), validIdToken(true));
    var reauthReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    reauthReq.addHeader(HttpHeaders.COOKIE, "__Host-tayt_session=prior-tok");
    var reauthRes = new MockHttpServletResponse();
    successHandler.onAuthenticationSuccess(
        reauthReq, reauthRes, new TestingAuthenticationToken(oidcUser, null));
    verify(adminAuthRepository).deleteSession(TokenDigests.sha256("prior-tok"));
    assertThat(reauthRes.getStatus()).isEqualTo(302);
    assertThat(reauthRes.getHeaders(HttpHeaders.SET_COOKIE))
        .anySatisfy(cookie -> assertThat(cookie).contains("__Host-tayt_session=new-tok"));
  }

  @Test
  void ceremonyGuardFilter_boundsDuplicatesAndErrors_rejectsFailClosed() throws Exception {
    var guard =
        Oauth2CeremonyGuardFilter.create(
            CONFIGURED,
            mock(GoogleLoginInitiator.class),
            AdminAuthBulkhead.create(adminAuthRepository),
            cookieSupport,
            FIXED_CLOCK);
    var chain = mock(FilterChain.class);

    var badPathReq = new MockHttpServletRequest("GET", "/api/auth/callback/%ZZ");
    var badPathRes = new MockHttpServletResponse();
    guard.doFilter(badPathReq, badPathRes, chain);
    assertThat(badPathRes.getStatus()).isEqualTo(400);

    var dupReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    dupReq.setParameter("code", "a", "b");
    dupReq.setParameter("state", "s");
    var dupRes = new MockHttpServletResponse();
    guard.doFilter(dupReq, dupRes, chain);
    assertThat(dupRes.getStatus()).isEqualTo(400);

    var oversizedReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    oversizedReq.setParameter("code", "a".repeat(2049));
    oversizedReq.setParameter("state", "s");
    var oversizedRes = new MockHttpServletResponse();
    guard.doFilter(oversizedReq, oversizedRes, chain);
    assertThat(oversizedRes.getStatus()).isEqualTo(400);

    var errorReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    errorReq.setParameter("error", "access_denied");
    errorReq.setParameter("state", "s-err");
    errorReq.addHeader(HttpHeaders.COOKIE, "__Secure-tayt_oauth_state=b-err");
    when(adminAuthRepository.consumeAuthorizationRequest(
            TokenDigests.sha256("s-err"), TokenDigests.sha256("b-err"), NOW))
        .thenReturn(
            Optional.of(
                new OauthAuthorizationRequestRecord(
                    uuidGenerator.nextEntityId(),
                    "n",
                    PKCE_VERIFIER,
                    "https://tayt.example/api/auth/callback/google",
                    NOW.plusSeconds(60))));
    var errorRes = new MockHttpServletResponse();
    guard.doFilter(errorReq, errorRes, chain);
    assertThat(errorRes.getStatus()).isEqualTo(400);
    assertThat(errorRes.getHeader(HttpHeaders.SET_COOKIE))
        .contains("__Secure-tayt_oauth_state=", "Max-Age=0");
    verifyNoInteractions(chain);
  }

  private static OAuth2AuthorizationCodeGrantRequest buildGrantRequest(
      ClientRegistration reg, String code) {
    var authReq =
        OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri(METADATA.authorizationEndpoint().toString())
            .clientId("client-id")
            .redirectUri("https://tayt.example/api/auth/callback/google")
            .state("state-1")
            .attributes(
                Map.of(
                    PkceParameterNames.CODE_VERIFIER,
                    PKCE_VERIFIER,
                    TaytOauth2AuthorizationRequestResolver.ATTR_PERSISTED_REDIRECT_URI,
                    "https://tayt.example/api/auth/callback/google"))
            .build();
    var authRes =
        OAuth2AuthorizationResponse.success(code)
            .redirectUri("https://tayt.example/api/auth/callback/google")
            .state("state-1")
            .build();
    return new OAuth2AuthorizationCodeGrantRequest(
        reg, new OAuth2AuthorizationExchange(authReq, authRes));
  }

  private static OAuth2AccessToken dummyAccessToken() {
    return new OAuth2AccessToken(
        OAuth2AccessToken.TokenType.BEARER, "discarded", NOW, NOW.plusSeconds(60));
  }

  private static OidcIdToken validIdToken(boolean emailVerified) {
    return new OidcIdToken(
        "jwt-token",
        NOW,
        NOW.plusSeconds(300),
        Map.of(
            "sub",
            "sub-1",
            "email",
            "ada@example.com",
            "email_verified",
            emailVerified,
            "name",
            "Ada"));
  }

  private static final class FakeTicker implements Ticker {
    private final AtomicLong nanos = new AtomicLong();

    private void advance(Duration delta) {
      nanos.addAndGet(delta.toNanos());
    }

    @Override
    public long read() {
      return nanos.get();
    }
  }
}
