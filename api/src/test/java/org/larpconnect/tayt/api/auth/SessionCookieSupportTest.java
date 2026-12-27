package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

final class SessionCookieSupportTest {
  private final SessionCookieSupport httpCookies =
      SessionCookieSupport.create(
          new AuthHttpSettings(
              URI.create("http://localhost:8080"),
              "tayt_session",
              Duration.ofHours(24),
              "tayt_oauth_state"));
  private final SessionCookieSupport httpsCookies =
      SessionCookieSupport.create(
          new AuthHttpSettings(
              URI.create("https://skein.example.com"),
              "custom_sid",
              Duration.ofHours(12),
              "custom_oauth_state"));

  @Test
  void extractSessionToken_missingCookieHeader_returnsNull() {
    var headers = new HttpHeaders();

    assertThat(httpCookies.extractSessionToken(headers)).isNull();
  }

  @Test
  void extractSessionToken_unmatchedAndMalformedCookies_returnsNull() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "other=value; malformed; =emptyname");

    assertThat(httpCookies.extractSessionToken(headers)).isNull();
  }

  @Test
  void extractSessionToken_singleCookieHeader_extractsMatchingValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "theme=dark; tayt_session=abc123_XYZ; lang=en");

    assertThat(httpCookies.extractSessionToken(headers)).isEqualTo("abc123_XYZ");
  }

  @Test
  void extractSessionToken_duplicateSameNameInSingleOrMultipleHeaders_returnsNull() {
    var singleHeader = new HttpHeaders();
    singleHeader.add(HttpHeaders.COOKIE, "tayt_session=attacker; tayt_session=victim");
    var multiHeader = new HttpHeaders();
    multiHeader.add(HttpHeaders.COOKIE, "tayt_session=first");
    multiHeader.add(HttpHeaders.COOKIE, "tayt_session=second");

    assertThat(httpCookies.extractSessionToken(singleHeader)).isNull();
    assertThat(httpCookies.extractSessionToken(multiHeader)).isNull();
  }

  @Test
  void extractSessionToken_httpsWithQuotedPrefixedCookie_unquotesMatchingValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "theme=dark");
    headers.add(HttpHeaders.COOKIE, "__Host-custom_sid=\"quoted-token\"");

    assertThat(httpsCookies.extractSessionToken(headers)).isEqualTo("quoted-token");
  }

  @Test
  void extractSessionToken_emptyValue_returnsEmptyString() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=");

    assertThat(httpCookies.extractSessionToken(headers)).isEmpty();
  }

  @Test
  void extractSessionToken_unclosedQuote_preservesRawValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=\"unclosed");

    assertThat(httpCookies.extractSessionToken(headers)).isEqualTo("\"unclosed");
  }

  @Test
  void extractOauthStateToken_missingCookieHeader_returnsNull() {
    assertThat(httpCookies.extractOauthStateToken(new HttpHeaders())).isNull();
  }

  @Test
  void extractOauthStateToken_matchingPrefixedCookie_extractsConfiguredNameValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=sid; __Secure-custom_oauth_state=bind-xyz");

    assertThat(httpsCookies.extractOauthStateToken(headers)).isEqualTo("bind-xyz");
    assertThat(httpsCookies.extractOauthStateToken(List.of("__Secure-custom_oauth_state=b1")))
        .isEqualTo("b1");
    assertThat(httpCookies.extractSessionToken(List.of("tayt_session=list-tok")))
        .isEqualTo("list-tok");
    assertThat(httpCookies.hasSessionCookie(headers)).isTrue();
    assertThat(httpCookies.hasSessionCookie(new HttpHeaders())).isFalse();
    assertThat(httpCookies.hasSessionCookie(List.of("other=1; tayt_session=stale"))).isTrue();
    assertThat(httpCookies.hasSessionCookie(List.of("other=1"))).isFalse();
  }

  @Test
  void formatSessionCookie_http_setsHttpOnlySameSiteLaxWithoutSecure() {
    var cookie = httpCookies.formatSessionCookie("raw-token-1", Duration.ofHours(24));

    assertThat(cookie)
        .contains("tayt_session=raw-token-1")
        .contains("Path=/")
        .contains("Max-Age=86400")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .doesNotContain("Secure")
        .doesNotContain("__Host-");
  }

  @Test
  void formatSessionCookie_https_setsHostPrefixAndSecure() {
    var cookie = httpsCookies.formatSessionCookie("raw-token-2", Duration.ofMinutes(30));

    assertThat(cookie)
        .contains("__Host-custom_sid=raw-token-2")
        .contains("Path=/")
        .contains("Max-Age=1800")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Secure");
  }

  @Test
  void formatClearSessionCookie_httpAndHttps_expireWithExpectedPrefixes() {
    assertThat(httpCookies.formatClearSessionCookie())
        .contains("tayt_session=", "Path=/", "Max-Age=0", "HttpOnly", "SameSite=Lax")
        .doesNotContain("Secure");
    assertThat(httpsCookies.formatClearSessionCookie())
        .contains(
            "__Host-custom_sid=", "Path=/", "Max-Age=0", "HttpOnly", "SameSite=Lax", "Secure");
  }

  @Test
  void formatOauthStateCookie_httpAndHttps_scopeToCallbackPathWithExpectedPrefixes() {
    assertThat(httpCookies.formatOauthStateCookie("binding-1", Duration.ofMinutes(10)))
        .contains(
            "tayt_oauth_state=binding-1",
            "Path=/api/auth/callback/google",
            "Max-Age=600",
            "HttpOnly",
            "SameSite=Lax")
        .doesNotContain("Secure");
    assertThat(httpsCookies.formatOauthStateCookie("binding-2", Duration.ofMinutes(5)))
        .contains(
            "__Secure-custom_oauth_state=binding-2",
            "Path=/api/auth/callback/google",
            "Max-Age=300",
            "HttpOnly",
            "SameSite=Lax",
            "Secure");
  }

  @Test
  void formatClearOauthStateCookie_httpAndHttps_expireWithExpectedPrefixes() {
    assertThat(httpCookies.formatClearOauthStateCookie())
        .contains(
            "tayt_oauth_state=",
            "Path=/api/auth/callback/google",
            "Max-Age=0",
            "HttpOnly",
            "SameSite=Lax")
        .doesNotContain("Secure");
    assertThat(httpsCookies.formatClearOauthStateCookie())
        .contains(
            "__Secure-custom_oauth_state=",
            "Path=/api/auth/callback/google",
            "Max-Age=0",
            "HttpOnly",
            "SameSite=Lax",
            "Secure");
  }
}
