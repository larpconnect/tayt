package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

final class AuthHttpFlowSupport {

  static final String LOGIN_PATH = "/api/auth/login/google";
  static final String CALLBACK_PATH = "/api/auth/callback/google";
  static final String SESSION_PATH = "/api/auth/session";
  static final String OAUTH_STATE_COOKIE_NAME = "tayt_oauth_state";
  static final String SESSION_COOKIE_NAME = ComposeAuthBrowserSupport.SESSION_COOKIE_NAME;
  static final String XSRF_COOKIE_NAME = "XSRF-TOKEN";
  static final String XSRF_HEADER_NAME = "X-XSRF-TOKEN";

  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();
  private static final Splitter COOKIE_ATTR_SPLITTER =
      Splitter.on(';').trimResults().omitEmptyStrings();

  private AuthHttpFlowSupport() {}

  static String fetchXsrfToken(ServingStackFixture fixture, @Nullable String sessionToken) {
    var headers =
        sessionToken == null
            ? ImmutableMap.<String, String>of()
            : ImmutableMap.of("Cookie", SESSION_COOKIE_NAME + "=" + sessionToken);
    var response = fixture.sendRequestWithHeaders("GET", SESSION_PATH, headers);
    assertThat(response.statusCode())
        .as("GET %s CSRF bootstrap status", SESSION_PATH)
        .isEqualTo(200);
    var xsrfHeader = requireSetCookieHeader(response.headerValues("set-cookie"), XSRF_COOKIE_NAME);
    return assertXsrfCookieIssued(xsrfHeader);
  }

  static InitiatedOidcCallback initiateLoginAndAuthorize(ServingStackFixture fixture) {
    var loginResponse = fixture.sendRequest("GET", LOGIN_PATH);
    assertThat(loginResponse.statusCode()).as("GET %s status", LOGIN_PATH).isEqualTo(302);
    contractValidator.assertValidResponse(
        loginResponse.method(),
        loginResponse.path(),
        loginResponse.statusCode(),
        loginResponse.contentType(),
        loginResponse.body(),
        loginResponse.headers());
    var authorizeLocation = requireNonNullHeader(loginResponse, "location");
    assertThat(authorizeLocation)
        .as("login redirect Location targeting oidc-stub /authorize")
        .startsWith(ComposeOidcStubSupport.OIDC_STUB_ISSUER_URI + "/authorize?");

    var oauthStateHeader =
        requireSetCookieHeader(loginResponse.headerValues("set-cookie"), OAUTH_STATE_COOKIE_NAME);
    var oauthStateValue = assertOauthStateCookieIssued(oauthStateHeader);

    var callbackUri = fixture.oidcStubClient().followAuthorize(URI.create(authorizeLocation));
    var expectedPrefix = ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL + CALLBACK_PATH + "?";
    assertThat(callbackUri.toString())
        .as("oidc-stub /authorize redirect targeting HAProxy callback")
        .startsWith(expectedPrefix);
    var callbackPathWithQuery = callbackUri.getRawPath() + "?" + callbackUri.getRawQuery();
    return new InitiatedOidcCallback(
        loginResponse, oauthStateHeader, oauthStateValue, callbackPathWithQuery);
  }

  static HttpProbeResponse sendCallbackWithoutCookie(
      ServingStackFixture fixture, String callbackPathWithQuery) {
    return fixture.sendRequest("GET", callbackPathWithQuery);
  }

  static HttpProbeResponse sendCallbackWithOauthStateCookie(
      ServingStackFixture fixture, String callbackPathWithQuery, String oauthStateValue) {
    return fixture.sendRequestWithHeaders(
        "GET",
        callbackPathWithQuery,
        ImmutableMap.of("Cookie", OAUTH_STATE_COOKIE_NAME + "=" + oauthStateValue));
  }

  static HttpProbeResponse postLogoutWithCsrf(
      ServingStackFixture fixture,
      String sessionToken,
      String xsrfCookieValue,
      @Nullable String xsrfHeaderValue) {
    var headers =
        ImmutableMap.<String, String>builder()
            .put(
                "Cookie",
                SESSION_COOKIE_NAME
                    + "="
                    + sessionToken
                    + "; "
                    + XSRF_COOKIE_NAME
                    + "="
                    + xsrfCookieValue)
            .put("Origin", ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL)
            .put("Sec-Fetch-Site", "same-origin");
    if (xsrfHeaderValue != null) {
      headers.put(XSRF_HEADER_NAME, xsrfHeaderValue);
    }
    return fixture.sendRequestWithHeaders("POST", "/api/auth/logout", headers.build());
  }

  static String assertSuccessfulCallbackAndExtractSessionToken(HttpProbeResponse callbackResponse) {
    assertThat(callbackResponse.statusCode()).as("callback success HTTP status").isEqualTo(302);
    contractValidator.assertValidResponse(
        callbackResponse.method(),
        callbackResponse.path(),
        callbackResponse.statusCode(),
        callbackResponse.contentType(),
        callbackResponse.body(),
        callbackResponse.headers());
    var setCookies = callbackResponse.headerValues("set-cookie");
    var oauthStateClearHeader = requireSetCookieHeader(setCookies, OAUTH_STATE_COOKIE_NAME);
    assertOauthStateCookieExpired(oauthStateClearHeader);
    var sessionCookieHeader = requireSetCookieHeader(setCookies, SESSION_COOKIE_NAME);
    return assertSessionCookieIssued(sessionCookieHeader);
  }

  static void assertConsumedCallbackFailureCookies(HttpProbeResponse callbackResponse) {
    var setCookies = callbackResponse.headerValues("set-cookie");
    assertThat(findSetCookieHeader(setCookies, SESSION_COOKIE_NAME))
        .as("no tayt_session cookie may be issued on callback failure")
        .isNull();
    var oauthStateClearHeader = requireSetCookieHeader(setCookies, OAUTH_STATE_COOKIE_NAME);
    assertOauthStateCookieExpired(oauthStateClearHeader);
  }

  static void assertUncorrelatedCallbackFailureCookies(HttpProbeResponse callbackResponse) {
    var setCookies = callbackResponse.headerValues("set-cookie");
    assertThat(findSetCookieHeader(setCookies, SESSION_COOKIE_NAME))
        .as("uncorrelated or forged callback failure must not emit tayt_session")
        .isNull();
    assertThat(findSetCookieHeader(setCookies, OAUTH_STATE_COOKIE_NAME))
        .as("uncorrelated or forged callback failure must not emit or clear tayt_oauth_state")
        .isNull();
  }

  private static String assertXsrfCookieIssued(String setCookieHeader) {
    var parsed = parseSetCookie(setCookieHeader);
    assertThat(parsed.name()).isEqualTo(XSRF_COOKIE_NAME);
    assertThat(parsed.value()).as("XSRF-TOKEN cookie value").isNotBlank();
    assertThat(parsed.httpOnly()).as("XSRF-TOKEN must be readable by SPA JavaScript").isFalse();
    assertThat(parsed.sameSite())
        .as("XSRF-TOKEN SameSite")
        .isNotNull()
        .satisfies(val -> assertThat(val.toLowerCase(Locale.ROOT)).isEqualTo("lax"));
    assertThat(parsed.path()).as("XSRF-TOKEN Path").isEqualTo("/");
    return parsed.value();
  }

  private static String assertOauthStateCookieIssued(String setCookieHeader) {
    var parsed = parseSetCookie(setCookieHeader);
    assertThat(parsed.name()).isEqualTo(OAUTH_STATE_COOKIE_NAME);
    assertThat(parsed.value()).as("tayt_oauth_state token value").isNotBlank();
    assertCommonOauthStateAttributes(parsed);
    assertThat(parsed.maxAgeSeconds()).as("tayt_oauth_state positive Max-Age").isGreaterThan(0);
    return parsed.value();
  }

  private static void assertOauthStateCookieExpired(String setCookieHeader) {
    var parsed = parseSetCookie(setCookieHeader);
    assertThat(parsed.name()).isEqualTo(OAUTH_STATE_COOKIE_NAME);
    assertThat(parsed.value()).as("expired tayt_oauth_state value").isEmpty();
    assertCommonOauthStateAttributes(parsed);
    assertThat(parsed.maxAgeSeconds()).as("expired tayt_oauth_state Max-Age").isEqualTo(0);
  }

  private static void assertCommonOauthStateAttributes(ParsedSetCookie parsed) {
    assertThat(parsed.httpOnly()).as("tayt_oauth_state HttpOnly").isTrue();
    assertThat(parsed.sameSite())
        .as("tayt_oauth_state SameSite")
        .isNotNull()
        .satisfies(val -> assertThat(val.toLowerCase(Locale.ROOT)).isEqualTo("lax"));
    assertThat(parsed.path()).as("tayt_oauth_state Path").isEqualTo(CALLBACK_PATH);
  }

  private static String assertSessionCookieIssued(String setCookieHeader) {
    var parsed = parseSetCookie(setCookieHeader);
    assertThat(parsed.name()).isEqualTo(SESSION_COOKIE_NAME);
    assertThat(parsed.value()).as("tayt_session token value").isNotBlank();
    assertThat(parsed.httpOnly()).as("tayt_session HttpOnly").isTrue();
    assertThat(parsed.sameSite())
        .as("tayt_session SameSite")
        .isNotNull()
        .satisfies(val -> assertThat(val.toLowerCase(Locale.ROOT)).isEqualTo("lax"));
    assertThat(parsed.path()).as("tayt_session Path").isEqualTo("/");
    assertThat(parsed.maxAgeSeconds()).as("tayt_session positive Max-Age").isGreaterThan(0);
    return parsed.value();
  }

  private static String requireNonNullHeader(HttpProbeResponse response, String name) {
    @Nullable String value = response.header(name);
    if (value == null) {
      throw new AssertionError(
          "Expected HTTP header '" + name + "' on " + response.method() + " " + response.path());
    }
    return value;
  }

  private static String requireSetCookieHeader(
      ImmutableList<String> setCookies, String expectedCookieName) {
    @Nullable String matched = findSetCookieHeader(setCookies, expectedCookieName);
    if (matched == null) {
      throw new AssertionError(
          "Expected Set-Cookie header for '" + expectedCookieName + "' but found: " + setCookies);
    }
    return matched;
  }

  private static @Nullable String findSetCookieHeader(
      ImmutableList<String> setCookies, String expectedCookieName) {
    var prefix = expectedCookieName + "=";
    for (var header : setCookies) {
      if (header.startsWith(prefix)) {
        return header;
      }
    }
    return null;
  }

  private static ParsedSetCookie parseSetCookie(String setCookieHeader) {
    var parts = COOKIE_ATTR_SPLITTER.splitToList(setCookieHeader);
    assertThat(parts).as("Set-Cookie segments").isNotEmpty();
    var nameValue = parts.getFirst();
    var eq = nameValue.indexOf('=');
    assertThat(eq).as("Set-Cookie name=value delimiter in '%s'", setCookieHeader).isGreaterThan(0);
    var name = nameValue.substring(0, eq).trim();
    var value = nameValue.substring(eq + 1).trim();
    return parseAttributes(name, value, ImmutableList.copyOf(parts.subList(1, parts.size())));
  }

  private static ParsedSetCookie parseAttributes(
      String name, String value, ImmutableList<String> attributes) {
    var httpOnly = false;
    @Nullable String path = null;
    @Nullable String sameSite = null;
    @Nullable Long maxAge = null;
    for (var attr : attributes) {
      var eq = attr.indexOf('=');
      if (eq < 0) {
        if ("httponly".equalsIgnoreCase(attr)) {
          httpOnly = true;
        }
      } else {
        var key = attr.substring(0, eq).trim().toLowerCase(Locale.ROOT);
        var attrValue = attr.substring(eq + 1).trim();
        switch (key) {
          case "path" -> path = attrValue;
          case "samesite" -> sameSite = attrValue;
          case "max-age" -> maxAge = Long.parseLong(attrValue);
          default -> {}
        }
      }
    }
    return new ParsedSetCookie(name, value, httpOnly, path, sameSite, maxAge);
  }

  @Immutable
  record InitiatedOidcCallback(
      HttpProbeResponse loginResponse,
      String oauthStateCookieHeader,
      String oauthStateCookieValue,
      String callbackPathWithQuery) {}

  @Immutable
  private record ParsedSetCookie(
      String name,
      String value,
      boolean httpOnly,
      @Nullable String path,
      @Nullable String sameSite,
      @Nullable Long maxAgeSeconds) {}
}
