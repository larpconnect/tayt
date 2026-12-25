package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

final class AuthHttpSettingsTest {
  @Test
  void propertyParsers_blankInputs_fallBackToDefaults() {
    assertThat(AuthHttpSettings.parsePublicBaseUrl(""))
        .isEqualTo(AuthHttpSettings.DEFAULT_PUBLIC_BASE_URL);
    assertThat(AuthHttpSettings.parsePublicBaseUrl("   "))
        .isEqualTo(AuthHttpSettings.DEFAULT_PUBLIC_BASE_URL);
    assertThat(AuthHttpSettings.resolveCookieName(" "))
        .isEqualTo(AuthHttpSettings.DEFAULT_SESSION_COOKIE_NAME);
    assertThat(AuthHttpSettings.parseSessionTtl(" "))
        .isEqualTo(AuthHttpSettings.DEFAULT_SESSION_TTL);
    assertThat(AuthHttpSettings.resolveOauthStateCookieName(" "))
        .isEqualTo(AuthHttpSettings.DEFAULT_OAUTH_STATE_COOKIE_NAME);
  }

  @Test
  void propertyParsers_nonBlankInputs_parseTrimmedValues() {
    assertThat(AuthHttpSettings.parsePublicBaseUrl(" https://skein.example.com:8443/ "))
        .isEqualTo(URI.create("https://skein.example.com:8443/"));
    assertThat(AuthHttpSettings.resolveCookieName(" custom_session ")).isEqualTo("custom_session");
    assertThat(AuthHttpSettings.parseSessionTtl(" PT6H ")).isEqualTo(Duration.ofHours(6));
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
    assertThat(localHttp.expectedOrigin()).isEqualTo("http://localhost:8080");
    assertThat(defaultHttpPort.secureCookie()).isFalse();
    assertThat(defaultHttpPort.expectedOrigin()).isEqualTo("http://example.com");
    assertThat(implicitHttpPort.expectedOrigin()).isEqualTo("http://example.com");
    assertThat(httpOn443.expectedOrigin()).isEqualTo("http://skein.example:443");
  }

  @Test
  void secureCookieAndExpectedOrigin_httpsSchemesAndPorts_normalizeCorrectly() {
    var defaultHttpsPort =
        new AuthHttpSettings(
            URI.create("HTTPS://Skein.Example:443/app"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var customHttpsPort =
        new AuthHttpSettings(
            URI.create("https://skein.example:8443"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");
    var httpsOn80 =
        new AuthHttpSettings(
            URI.create("https://skein.example:80"),
            "tayt_session",
            Duration.ofHours(24),
            "tayt_oauth_state");

    assertThat(defaultHttpsPort.secureCookie()).isTrue();
    assertThat(defaultHttpsPort.expectedOrigin()).isEqualTo("https://skein.example");
    assertThat(customHttpsPort.secureCookie()).isTrue();
    assertThat(customHttpsPort.expectedOrigin()).isEqualTo("https://skein.example:8443");
    assertThat(httpsOn80.expectedOrigin()).isEqualTo("https://skein.example:80");
  }

  @Test
  void constructor_invalidValues_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("/relative"), "tayt_session", Duration.ofHours(1), "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("ftp://example.com"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("https:///missing-host"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("http://localhost:8080"), " ", Duration.ofHours(1), "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("http://localhost:8080"),
                "tayt_session",
                Duration.ZERO,
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("http://localhost:8080"),
                "tayt_session",
                Duration.ofSeconds(-5),
                "tayt_oauth_state"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("http://localhost:8080"), "tayt_session", Duration.ofHours(1), "  "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthHttpSettings(
                URI.create("http://localhost:8080"),
                "tayt_session",
                Duration.ofHours(1),
                "tayt_session"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
