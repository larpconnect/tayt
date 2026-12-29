package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

final class AuthHttpSettingsTest {
  @Test
  void propertyParsers_blankCookieNames_fallBackToDefaults() {
    assertThat(AuthHttpSettings.resolveCookieName(" "))
        .isEqualTo(AuthHttpSettings.DEFAULT_SESSION_COOKIE_NAME);
    assertThat(AuthHttpSettings.resolveOauthStateCookieName(" "))
        .isEqualTo(AuthHttpSettings.DEFAULT_OAUTH_STATE_COOKIE_NAME);
  }

  @Test
  void parsePublicBaseUrl_blankInput_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> AuthHttpSettings.parsePublicBaseUrl(""))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not be blank");
    assertThatThrownBy(() -> AuthHttpSettings.parsePublicBaseUrl("   "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not be blank");
  }

  @Test
  void propertyParsers_nonBlankInputs_parseTrimmedValues() {
    assertThat(AuthHttpSettings.parsePublicBaseUrl(" https://skein.example.com:8443/ "))
        .isEqualTo(URI.create("https://skein.example.com:8443/"));
    assertThat(AuthHttpSettings.resolveCookieName(" custom_session ")).isEqualTo("custom_session");
    assertThat(AuthHttpSettings.resolveOauthStateCookieName(" custom_oauth_state "))
        .isEqualTo("custom_oauth_state");
  }

  @Test
  void secureCookieAndExpectedOrigin_httpSchemesAndPorts_normalizeCorrectly() {
    var localHttp =
        new AuthHttpSettings(
            URI.create("http://localhost:8080"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var defaultHttpPort =
        new AuthHttpSettings(
            URI.create("HTTP://Example.COM:80/"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var implicitHttpPort =
        new AuthHttpSettings(
            URI.create("http://example.com"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var httpOn443 =
        new AuthHttpSettings(
            URI.create("http://skein.example:443"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");

    assertThat(localHttp.secureCookie()).isFalse();
    assertThat(localHttp.effectiveSessionCookieName()).isEqualTo("tayt_session");
    assertThat(localHttp.effectiveOauthStateCookieName()).isEqualTo("tayt_oauth_state");
    assertThat(localHttp.expectedOrigin()).isEqualTo("http://localhost:8080");
    assertThat(defaultHttpPort.secureCookie()).isFalse();
    assertThat(defaultHttpPort.expectedOrigin()).isEqualTo("http://example.com");
    assertThat(implicitHttpPort.expectedOrigin()).isEqualTo("http://example.com");
    assertThat(httpOn443.expectedOrigin()).isEqualTo("http://skein.example:443");
  }

  @Test
  void secureCookieAndExpectedOrigin_httpsSchemesAndPrefixes_normalizeCorrectly() {
    var defaultHttpsPort =
        new AuthHttpSettings(
            URI.create("HTTPS://Skein.Example:443/"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var alreadyPrefixed =
        new AuthHttpSettings(
            URI.create("https://skein.example:8443"),
            "__Host-sid",
            Duration.ofHours(24),
            "__Secure-state");
    var httpsOn80 =
        new AuthHttpSettings(
            URI.create("https://skein.example:80"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");

    assertThat(defaultHttpsPort.secureCookie()).isTrue();
    assertThat(defaultHttpsPort.effectiveSessionCookieName()).isEqualTo("__Host-tayt_session");
    assertThat(defaultHttpsPort.effectiveOauthStateCookieName())
        .isEqualTo("__Secure-tayt_oauth_state");
    assertThat(defaultHttpsPort.expectedOrigin()).isEqualTo("https://skein.example");
    assertThat(alreadyPrefixed.effectiveSessionCookieName()).isEqualTo("__Host-sid");
    assertThat(alreadyPrefixed.effectiveOauthStateCookieName()).isEqualTo("__Secure-state");
    assertThat(httpsOn80.expectedOrigin()).isEqualTo("https://skein.example:80");
  }

  @Test
  void constructor_invalidSchemeHostOrPort_throwsRedactedIllegalArgumentException() {
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("/relative"), "tayt_session", Duration.ofHours(1), "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("[invalid URI]");
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("ftp://user:ftp-secret@example.com?token=qsecret"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ftp://example.com")
        .hasMessageNotContaining("ftp-secret")
        .hasMessageNotContaining("qsecret");
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https:///missing-host"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https://skein.example:70000"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("port must be between 1 and 65535");
  }

  @Test
  void constructor_disallowedUrlComponents_throwsRedactedIllegalArgumentException() {
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https://user:pass-secret@skein.example"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("pass-secret");
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https://skein.example?token=query-secret"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("query-secret");
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https://skein.example#frag-secret"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("frag-secret");
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https://skein.example/app"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void constructor_invalidOrReservedCookieNames_throwsIllegalArgumentException() {
    var http = URI.create("http://localhost:8080");
    var maxName = "a".repeat(128);

    assertThatThrownBy(() -> new AuthHttpSettings(http, " ", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "bad;name", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "bad name", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, maxName + "a", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "XSRF-TOKEN", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("XSRF-TOKEN");
    assertThatThrownBy(() -> new AuthHttpSettings(http, "sid", Duration.ofHours(1), "xsrf-token"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("XSRF-TOKEN");
  }

  @Test
  void constructor_cookiePrefixesOverHttp_throwsIllegalArgumentException() {
    var http = URI.create("http://localhost:8080");

    assertThatThrownBy(() -> new AuthHttpSettings(http, "__Host-sid", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "__Secure-sid", Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "sid", Duration.ofHours(1), "__Host-s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "sid", Duration.ofHours(1), "__Secure-s"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void constructor_mismatchedSessionCookiePrefixOverHttps_throwsIllegalArgumentException() {
    var https = URI.create("https://skein.example");

    assertThatThrownBy(
            () -> new AuthHttpSettings(https, "__Secure-sid", Duration.ofHours(1), "oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("__Secure-");
  }

  @Test
  void constructor_mismatchedOauthStateCookiePrefixOverHttps_throwsIllegalArgumentException() {
    var https = URI.create("https://skein.example");

    assertThatThrownBy(
            () -> new AuthHttpSettings(https, "sid", Duration.ofHours(1), "__Host-oauth_state"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("__Host-");
  }

  @Test
  void constructor_effectivePrefixedCookieNameExceedsMaxLength_throwsIllegalArgumentException() {
    var https = URI.create("https://skein.example");
    var maxName = "a".repeat(128);

    assertThatThrownBy(() -> new AuthHttpSettings(https, maxName, Duration.ofHours(1), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(https, "sid", Duration.ofHours(1), maxName))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void constructor_outOfRangeSessionTtl_throwsIllegalArgumentException() {
    var http = URI.create("http://localhost:8080");

    assertThatThrownBy(() -> new AuthHttpSettings(http, "sid", Duration.ZERO, "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "sid", Duration.ofMillis(999), "s"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthHttpSettings(http, "sid", Duration.ofDays(31), "s"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void constructor_duplicateEffectiveCookieNames_throwsIllegalArgumentException() {
    var http = URI.create("http://localhost:8080");

    assertThatThrownBy(
            () -> new AuthHttpSettings(http, "tayt_session", Duration.ofHours(1), "tayt_session"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
