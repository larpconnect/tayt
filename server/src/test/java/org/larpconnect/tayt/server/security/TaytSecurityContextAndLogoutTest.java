package org.larpconnect.tayt.server.security;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableList;
import jakarta.servlet.FilterChain;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SameOriginRequestValidator;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.SessionFactorGrant;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.web.context.HttpRequestResponseHolder;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.security.web.csrf.InvalidCsrfTokenException;

@ExtendWith(MockitoExtension.class)
final class TaytSecurityContextAndLogoutTest {
  private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final AuthHttpSettings HTTP_SETTINGS =
      new AuthHttpSettings(
          URI.create("http://localhost:8080"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");
  private static final AuthHttpSettings HTTPS_SETTINGS =
      new AuthHttpSettings(
          URI.create("https://tayt.example"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final SessionCookieSupport cookieSupport = SessionCookieSupport.create(HTTP_SETTINGS);
  @Mock private AdminAuthRepository adminAuthRepository;

  @Test
  // Covers deprecated loadContext(HttpRequestResponseHolder) compatibility alongside deferred load.
  @SuppressWarnings("deprecation")
  void databaseSecurityContextRepository_activeSession_restoresPrincipalAndFactorTimestamp() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    var issuedAt = NOW.minusSeconds(120);
    var record =
        new UserSessionRecord(
            userId,
            publicId,
            issuedAt,
            NOW.plusSeconds(3600),
            ImmutableList.of(
                new SessionFactorGrant(
                    FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY, issuedAt)));
    when(adminAuthRepository.findActiveSession(TokenDigests.sha256("active-tok"), NOW))
        .thenReturn(Optional.of(record));
    var repo =
        DatabaseSecurityContextRepository.create(
            AdminAuthBulkhead.create(adminAuthRepository), cookieSupport, FIXED_CLOCK);

    var req = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");
    req.addHeader(HttpHeaders.COOKIE, "tayt_session=active-tok");
    assertThat(repo.containsContext(req)).isTrue();

    var deferred = repo.loadDeferredContext(req);
    assertThat(deferred.isGenerated()).isFalse();
    var auth = requireNonNull(deferred.get().getAuthentication());
    assertThat(auth.getPrincipal()).isEqualTo(new TaytAuthenticatedPrincipal(userId, publicId));
    assertThat(auth.getAuthorities())
        .anySatisfy(authority -> {
          assertThat(authority).isInstanceOf(FactorGrantedAuthority.class);
          var factor = (FactorGrantedAuthority) authority;
          assertThat(factor.getAuthority())
              .isEqualTo(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY);
          assertThat(factor.getIssuedAt()).isEqualTo(issuedAt);
        });
    verify(adminAuthRepository, times(1)).findActiveSession(any(), any());

    var loaded =
        repo.loadContext(new HttpRequestResponseHolder(req, new MockHttpServletResponse()));
    assertThat(loaded.getAuthentication()).isNotNull();
    repo.saveContext(loaded, req, new MockHttpServletResponse());
  }

  @Test
  void databaseSecurityContextRepository_missingBlankOrUnknownCookie_returnsEmptyContext() {
    when(adminAuthRepository.findActiveSession(TokenDigests.sha256("expired"), NOW))
        .thenReturn(Optional.empty());
    var repo =
        DatabaseSecurityContextRepository.create(
            AdminAuthBulkhead.create(adminAuthRepository), cookieSupport, FIXED_CLOCK);

    var noCookie = new MockHttpServletRequest("GET", "/api/auth/session");
    assertThat(repo.containsContext(noCookie)).isFalse();
    assertThat(repo.loadDeferredContext(noCookie).isGenerated()).isTrue();

    var blankCookie = new MockHttpServletRequest("GET", "/api/auth/session");
    blankCookie.addHeader(HttpHeaders.COOKIE, "tayt_session=   ");
    assertThat(repo.containsContext(blankCookie)).isFalse();
    assertThat(repo.loadDeferredContext(blankCookie).get().getAuthentication()).isNull();

    var expiredCookie = new MockHttpServletRequest("GET", "/api/auth/session");
    expiredCookie.addHeader(HttpHeaders.COOKIE, "tayt_session=expired");
    assertThat(repo.loadDeferredContext(expiredCookie).get().getAuthentication()).isNull();
  }

  @Test
  void databaseSecurityContextRepository_loaderFailure_rethrowsSameExceptionOnRepeatedGet() {
    var failure = new InvocationRejectedException("busy", this);
    when(adminAuthRepository.findActiveSession(TokenDigests.sha256("busy-tok"), NOW))
        .thenThrow(failure);
    var repo =
        DatabaseSecurityContextRepository.create(
            AdminAuthBulkhead.create(adminAuthRepository), cookieSupport, FIXED_CLOCK);
    var req = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");
    req.addHeader(HttpHeaders.COOKIE, "tayt_session=busy-tok");

    var deferred = repo.loadDeferredContext(req);
    assertThatThrownBy(deferred::get).isSameAs(failure);
    assertThatThrownBy(deferred::get).isSameAs(failure);
    verify(adminAuthRepository, times(1)).findActiveSession(any(), any());
  }

  @Test
  void logoutHandlers_withAndWithoutSessionCookie_deleteHashAndEmit204() {
    var logoutHandler =
        DatabaseSessionLogoutHandler.create(
            AdminAuthBulkhead.create(adminAuthRepository), cookieSupport);
    var successHandler = TaytLogoutSuccessHandler.create();

    var reqWithCookie = new MockHttpServletRequest("POST", "/api/auth/logout");
    reqWithCookie.addHeader(HttpHeaders.COOKIE, "tayt_session=live-tok");
    var resWithCookie = new MockHttpServletResponse();
    logoutHandler.logout(reqWithCookie, resWithCookie, null);
    successHandler.onLogoutSuccess(reqWithCookie, resWithCookie, null);
    verify(adminAuthRepository).deleteSession(TokenDigests.sha256("live-tok"));
    assertThat(resWithCookie.getStatus()).isEqualTo(204);
    assertThat(resWithCookie.getHeader(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Max-Age=0");

    var reqNoCookie = new MockHttpServletRequest("POST", "/api/auth/logout");
    var resNoCookie = new MockHttpServletResponse();
    logoutHandler.logout(reqNoCookie, resNoCookie, null);
    verify(adminAuthRepository, times(1)).deleteSession(any());
    assertThat(resNoCookie.getHeader(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Max-Age=0");
  }

  @Test
  void entryPointAndAccessDeniedHandler_problemResponses_writeStatusAndClearStaleCookies()
      throws Exception {
    var entryPoint = TaytAuthenticationEntryPoint.create(cookieSupport);
    var reqNoCookie = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");
    var resNoCookie = new MockHttpServletResponse();
    entryPoint.commence(reqNoCookie, resNoCookie, new BadCredentialsException("missing"));
    assertThat(resNoCookie.getStatus()).isEqualTo(401);
    assertThat(resNoCookie.getHeader(HttpHeaders.SET_COOKIE)).isNull();

    var reqStale = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");
    reqStale.addHeader(HttpHeaders.COOKIE, "tayt_session=stale");
    var resStale = new MockHttpServletResponse();
    entryPoint.commence(reqStale, resStale, new BadCredentialsException("stale"));
    assertThat(resStale.getStatus()).isEqualTo(401);
    assertThat(resStale.getHeader(HttpHeaders.SET_COOKIE)).contains("tayt_session=", "Max-Age=0");

    var deniedHandler = TaytAccessDeniedHandler.create();
    var csrfRes = new MockHttpServletResponse();
    deniedHandler.handle(
        new MockHttpServletRequest("POST", "/api/auth/logout"),
        csrfRes,
        new InvalidCsrfTokenException(
            new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "expected"), "bad"));
    assertThat(csrfRes.getStatus()).isEqualTo(403);
    assertThat(csrfRes.getContentAsString()).contains("Invalid or missing CSRF token.");

    var accessRes = new MockHttpServletResponse();
    deniedHandler.handle(
        new MockHttpServletRequest("GET", "/api/v1/users/me/profile"),
        accessRes,
        new AccessDeniedException("denied"));
    assertThat(accessRes.getStatus()).isEqualTo(403);
    assertThat(accessRes.getContentAsString()).contains("Access denied.");
  }

  @Test
  void sameOriginAndProbeFilter_pathPredicates_classifyProbesCeremoniesAndMutations() {
    assertThat(SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("GET", "/healthz")).isTrue();
    assertThat(SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("POST", "/healthz")).isTrue();
    assertThat(
            SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("HEAD", "/actuator/health/live"))
        .isTrue();
    assertThat(SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("GET", "/actuator/health"))
        .isTrue();
    assertThat(
            SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("GET", "/api/auth/login/google"))
        .isTrue();
    assertThat(
            SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission(
                "GET", "/api/auth/callback/google"))
        .isTrue();
    assertThat(SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("GET", "/api/auth/session"))
        .isFalse();
    assertThat(SameOriginAndProbeFilter.shouldSkipCsrfCookieEmission("POST", "/api/auth/logout"))
        .isFalse();

    assertThat(SameOriginAndProbeFilter.requiresSameOriginCheck("POST", "/api/auth/logout"))
        .isTrue();
    assertThat(
            SameOriginAndProbeFilter.requiresSameOriginCheck("PATCH", "/api/v1/users/me/profile"))
        .isTrue();
    assertThat(SameOriginAndProbeFilter.requiresSameOriginCheck("PUT", "/api/v1")).isTrue();
    assertThat(SameOriginAndProbeFilter.requiresSameOriginCheck("DELETE", "/api/v1/x")).isTrue();
    assertThat(SameOriginAndProbeFilter.requiresSameOriginCheck("GET", "/api/v1/users/me/profile"))
        .isFalse();
  }

  @Test
  void sameOriginAndProbeFilter_crossSiteErrorsAndBadPaths_rejectsAndExpiresConsumedState()
      throws Exception {
    var filter =
        SameOriginAndProbeFilter.create(
            SameOriginRequestValidator.create(HTTP_SETTINGS), cookieSupport);
    var badPathRes = new MockHttpServletResponse();
    FilterChain chain = mock(FilterChain.class);
    filter.doFilter(new MockHttpServletRequest("GET", "/api/%ZZ"), badPathRes, chain);
    assertThat(badPathRes.getStatus()).isEqualTo(400);

    var badOriginReq = new MockHttpServletRequest("POST", "/api/auth/logout");
    badOriginReq.addHeader(HttpHeaders.ORIGIN, "https://evil.example");
    var badOriginRes = new MockHttpServletResponse();
    filter.doFilter(badOriginReq, badOriginRes, chain);
    assertThat(badOriginRes.getStatus()).isEqualTo(403);
    verifyNoInteractions(chain);

    var busyReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    busyReq.setAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE, true);
    var busyRes = new MockHttpServletResponse();
    filter.doFilter(
        busyReq,
        busyRes,
        (req, res) -> {
          throw new InvocationRejectedException("busy", this);
        });
    assertThat(busyRes.getStatus()).isEqualTo(503);
    assertThat(busyRes.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(busyRes.getHeader(HttpHeaders.SET_COOKIE))
        .contains("tayt_oauth_state=", "Max-Age=0");

    var errorReq = new MockHttpServletRequest("GET", "/api/auth/callback/google");
    errorReq.setAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE, true);
    var errorRes = new MockHttpServletResponse();
    filter.doFilter(
        errorReq,
        errorRes,
        (req, res) -> {
          throw new IllegalStateException("secret failure");
        });
    assertThat(errorRes.getStatus()).isEqualTo(500);
    assertThat(errorRes.getContentAsString()).doesNotContain("secret failure");
    assertThat(errorRes.getHeader(HttpHeaders.SET_COOKIE))
        .contains("tayt_oauth_state=", "Max-Age=0");

    assertThatThrownBy(() ->
            filter.doFilter(
                new MockHttpServletRequest("GET", "/api/v1/users/me/profile"),
                new MockHttpServletResponse(),
                (req, res) -> {
                  throw new AccessDeniedException("pass through");
                }))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  void csrfTokenRepository_httpsSettings_setsSecureSameSiteLaxNonHttpOnlyCookie() {
    var httpsRepository = TaytSecurityConfiguration.createCsrfTokenRepository(HTTPS_SETTINGS);
    var httpsResponse = new MockHttpServletResponse();
    httpsRepository.saveToken(
        new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "tok-123"),
        new MockHttpServletRequest(),
        httpsResponse);

    var httpsCookie = requireNonNull(httpsResponse.getCookie("XSRF-TOKEN"));
    assertThat(httpsCookie.getValue()).isEqualTo("tok-123");
    assertThat(httpsCookie.getPath()).isEqualTo("/");
    assertThat(httpsCookie.getSecure()).isTrue();
    assertThat(httpsCookie.isHttpOnly()).isFalse();
    assertThat(httpsCookie.getAttribute("SameSite")).isEqualTo("Lax");

    var httpRepository = TaytSecurityConfiguration.createCsrfTokenRepository(HTTP_SETTINGS);
    var httpResponse = new MockHttpServletResponse();
    httpRepository.saveToken(
        new DefaultCsrfToken("X-XSRF-TOKEN", "_csrf", "tok-456"),
        new MockHttpServletRequest(),
        httpResponse);

    var httpCookie = requireNonNull(httpResponse.getCookie("XSRF-TOKEN"));
    assertThat(httpCookie.getSecure()).isFalse();
    assertThat(httpCookie.getAttribute("SameSite")).isEqualTo("Lax");
  }

  @Test
  void noOpAuthorizedClientRepository_tokensDiscarded_neverStoresOrLoadsUpstreamTokens() {
    var repo = NoOpOauth2AuthorizedClientRepository.create();
    var req = new MockHttpServletRequest();
    var res = new MockHttpServletResponse();
    var client = mock(OAuth2AuthorizedClient.class);
    var auth = mock(Authentication.class);

    repo.saveAuthorizedClient(client, auth, req, res);
    OAuth2AuthorizedClient loaded = repo.loadAuthorizedClient("google", auth, req);
    assertThat(loaded).isNull();
    repo.removeAuthorizedClient("google", auth, req, res);
    verify(client, never()).getAccessToken();
    assertThat(SecurityContextHolder.createEmptyContext().getAuthentication()).isNull();
  }
}
