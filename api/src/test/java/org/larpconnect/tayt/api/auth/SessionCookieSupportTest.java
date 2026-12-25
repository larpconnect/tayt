package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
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

    var token = httpCookies.extractSessionToken(headers);

    assertThat(token).isNull();
  }

  @Test
  void extractSessionToken_unmatchedAndMalformedCookies_returnsNull() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "other=value; malformed; =emptyname");

    var token = httpCookies.extractSessionToken(headers);

    assertThat(token).isNull();
  }

  @Test
  void extractSessionToken_singleCookieHeader_extractsMatchingValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "theme=dark; tayt_session=abc123_XYZ; lang=en");

    var token = httpCookies.extractSessionToken(headers);

    assertThat(token).isEqualTo("abc123_XYZ");
  }

  @Test
  void extractSessionToken_multipleCookieHeadersWithQuotedValue_unquotesMatchingValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "theme=dark");
    headers.add(HttpHeaders.COOKIE, "custom_sid=\"quoted-token\"");

    var token = httpsCookies.extractSessionToken(headers);

    assertThat(token).isEqualTo("quoted-token");
  }

  @Test
  void extractSessionToken_emptyValue_returnsEmptyString() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=");

    var token = httpCookies.extractSessionToken(headers);

    assertThat(token).isEmpty();
  }

  @Test
  void extractSessionToken_unclosedQuote_preservesRawValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=\"unclosed");

    var token = httpCookies.extractSessionToken(headers);

    assertThat(token).isEqualTo("\"unclosed");
  }

  @Test
  void extractOauthStateToken_missingCookieHeader_returnsNull() {
    var headers = new HttpHeaders();

    var token = httpCookies.extractOauthStateToken(headers);

    assertThat(token).isNull();
  }

  @Test
  void extractOauthStateToken_matchingCookie_extractsConfiguredNameValue() {
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=sid; custom_oauth_state=bind-xyz");

    var token = httpsCookies.extractOauthStateToken(headers);

    assertThat(token).isEqualTo("bind-xyz");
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
        .doesNotContain("Secure");
  }

  @Test
  void formatSessionCookie_https_setsHttpOnlySameSiteLaxAndSecure() {
    var cookie = httpsCookies.formatSessionCookie("raw-token-2", Duration.ofMinutes(30));

    assertThat(cookie)
        .contains("custom_sid=raw-token-2")
        .contains("Path=/")
        .contains("Max-Age=1800")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Secure");
  }

  @Test
  void formatClearSessionCookie_http_expiresCookieImmediatelyWithoutSecure() {
    var cookie = httpCookies.formatClearSessionCookie();

    assertThat(cookie)
        .contains("tayt_session=")
        .contains("Path=/")
        .contains("Max-Age=0")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .doesNotContain("Secure");
  }

  @Test
  void formatClearSessionCookie_https_expiresCookieImmediatelyWithSecure() {
    var cookie = httpsCookies.formatClearSessionCookie();

    assertThat(cookie)
        .contains("custom_sid=")
        .contains("Path=/")
        .contains("Max-Age=0")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Secure");
  }

  @Test
  void formatOauthStateCookie_http_scopesToCallbackPathWithoutSecure() {
    var cookie = httpCookies.formatOauthStateCookie("binding-1", Duration.ofMinutes(10));

    assertThat(cookie)
        .contains("tayt_oauth_state=binding-1")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=600")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .doesNotContain("Secure");
  }

  @Test
  void formatOauthStateCookie_https_scopesToCallbackPathWithSecure() {
    var cookie = httpsCookies.formatOauthStateCookie("binding-2", Duration.ofMinutes(5));

    assertThat(cookie)
        .contains("custom_oauth_state=binding-2")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=300")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Secure");
  }

  @Test
  void formatClearOauthStateCookie_http_expiresCallbackScopedCookieWithoutSecure() {
    var cookie = httpCookies.formatClearOauthStateCookie();

    assertThat(cookie)
        .contains("tayt_oauth_state=")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=0")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .doesNotContain("Secure");
  }

  @Test
  void formatClearOauthStateCookie_https_expiresCallbackScopedCookieWithSecure() {
    var cookie = httpsCookies.formatClearOauthStateCookie();

    assertThat(cookie)
        .contains("custom_oauth_state=")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=0")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Secure");
  }
}
