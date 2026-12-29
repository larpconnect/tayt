package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;

final class GoogleOidcSettingsTest {
  @Test
  void parseIssuerUri_blankAndExplicitValues_resolveExpectedUri() {
    assertThat(GoogleOidcSettings.parseIssuerUri("   "))
        .isEqualTo(GoogleOidcSettings.DEFAULT_ISSUER_URI);
    assertThat(GoogleOidcSettings.parseIssuerUri(" http://oidc-stub:8080/ "))
        .isEqualTo(URI.create("http://oidc-stub:8080/"));
    assertThat(GoogleOidcSettings.sanitizeIssuerUriForMessage("   ")).isEmpty();
    assertThat(GoogleOidcSettings.sanitizeIssuerUriForMessage("not a uri"))
        .isEqualTo("[invalid URI]");
    assertThat(
            GoogleOidcSettings.sanitizeIssuerUriForMessage(
                "https://user:secret@oidc.example.com:8443/realm?tok=1#frag"))
        .isEqualTo("https://oidc.example.com:8443/realm");
  }

  @Test
  void constructor_validSettings_normalizesIssuerAndRedactsSecretInToString() {
    var settings =
        new GoogleOidcSettings(
            " client-id ",
            " super-secret-value ",
            URI.create("https://accounts.google.com///"),
            Duration.ofMinutes(10),
            Duration.ofSeconds(5),
            Duration.ofSeconds(5));

    assertThat(settings.clientId()).isEqualTo("client-id");
    assertThat(settings.clientSecret()).isEqualTo("super-secret-value");
    assertThat(settings.isConfigured()).isTrue();
    assertThat(settings.hasPartialCredentials()).isFalse();
    assertThat(settings.issuerUriString()).isEqualTo("https://accounts.google.com");
    assertThat(settings.discoveryUri())
        .isEqualTo(URI.create("https://accounts.google.com/.well-known/openid-configuration"));
    assertThat(settings.toString())
        .contains("clientId=client-id")
        .contains("clientSecret=[REDACTED]")
        .doesNotContain("super-secret-value");
  }

  @Test
  void isConfigured_missingOrBlankCredentials_returnsFalse() {
    var emptyBoth = settings("", "");
    var emptySecret = settings("client-id", "   ");
    var emptyClientId = settings("   ", "client-secret");

    assertThat(emptyBoth.isConfigured()).isFalse();
    assertThat(emptyBoth.hasPartialCredentials()).isFalse();
    assertThat(emptySecret.isConfigured()).isFalse();
    assertThat(emptySecret.hasPartialCredentials()).isTrue();
    assertThat(emptyClientId.isConfigured()).isFalse();
    assertThat(emptyClientId.hasPartialCredentials()).isTrue();
  }

  @Test
  void constructor_invalidIssuerUris_throwsRedactedIllegalArgumentException() {
    assertThatThrownBy(() -> settingsWithIssuer(URI.create("/relative")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("[invalid URI]");
    assertThatThrownBy(
            () -> settingsWithIssuer(URI.create("ftp://user:ftp-secret@accounts.google.com")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("ftp-secret");
    assertThatThrownBy(() -> settingsWithIssuer(URI.create("https:///no-host")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> settingsWithIssuer(URI.create("https://user:pass-secret@accounts.google.com")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("userInfo")
        .hasMessageNotContaining("pass-secret");
    assertThatThrownBy(
            () -> settingsWithIssuer(URI.create("https://accounts.google.com?token=query-secret")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("query-secret");
    assertThatThrownBy(
            () -> settingsWithIssuer(URI.create("https://accounts.google.com#frag-secret")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining("frag-secret");
  }

  @Test
  void constructor_outOfRangeDurations_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            settingsWithDurations(Duration.ZERO, Duration.ofSeconds(5), Duration.ofSeconds(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settingsWithDurations(
                Duration.ofSeconds(-1), Duration.ofSeconds(5), Duration.ofSeconds(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settingsWithDurations(
                Duration.ofHours(2), Duration.ofSeconds(5), Duration.ofSeconds(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settingsWithDurations(
                Duration.ofMinutes(1), Duration.ofNanos(500_000), Duration.ofSeconds(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settingsWithDurations(
                Duration.ofMinutes(1), Duration.ofSeconds(31), Duration.ofSeconds(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settingsWithDurations(Duration.ofMinutes(1), Duration.ofSeconds(5), Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            settingsWithDurations(
                Duration.ofMinutes(1), Duration.ofSeconds(5), Duration.ofSeconds(31)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void authValueRecords_validationAndRedaction_enforceInvariants() {
    var exchanged = new OidcTokenExchangeResult.Exchanged("eyJ.secret.jwt");
    assertThat(exchanged.toString()).contains("[REDACTED]").doesNotContain("eyJ.secret.jwt");
    assertThatThrownBy(() -> new OidcTokenExchangeResult.Exchanged("  "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OidcTokenExchangeResult.Failed(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OidcTokenExchangeResult.Unavailable(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new OidcDiscoveryResult.Failed(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new IdTokenVerificationResult.Rejected(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new IdTokenVerificationResult.Unavailable(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new OidcProviderMetadata(
                " ",
                URI.create("https://example.com/auth"),
                URI.create("https://example.com/token"),
                URI.create("https://example.com/jwks")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new VerifiedOidcIdentity(" ", "a@b.com", "Alice"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new VerifiedOidcIdentity("sub-1", " ", "Alice"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new VerifiedOidcIdentity("sub-1", "a@b.com", " "))
        .isInstanceOf(IllegalArgumentException.class);
    var identity = new VerifiedOidcIdentity(" sub-1 ", " Alice@Example.COM ", " Alice ");
    assertThat(identity.subject()).isEqualTo("sub-1");
    assertThat(identity.email()).isEqualTo("alice@example.com");
    assertThat(identity.displayName()).isEqualTo("Alice");
  }

  private static GoogleOidcSettings settings(String clientId, String clientSecret) {
    return new GoogleOidcSettings(
        clientId,
        clientSecret,
        GoogleOidcSettings.DEFAULT_ISSUER_URI,
        GoogleOidcSettings.DEFAULT_AUTHORIZATION_REQUEST_TTL,
        GoogleOidcSettings.DEFAULT_HTTP_CONNECT_TIMEOUT,
        GoogleOidcSettings.DEFAULT_HTTP_READ_TIMEOUT);
  }

  private static GoogleOidcSettings settingsWithIssuer(URI issuerUri) {
    return new GoogleOidcSettings(
        "id",
        "secret",
        issuerUri,
        GoogleOidcSettings.DEFAULT_AUTHORIZATION_REQUEST_TTL,
        GoogleOidcSettings.DEFAULT_HTTP_CONNECT_TIMEOUT,
        GoogleOidcSettings.DEFAULT_HTTP_READ_TIMEOUT);
  }

  private static GoogleOidcSettings settingsWithDurations(
      Duration authTtl, Duration connectTimeout, Duration readTimeout) {
    return new GoogleOidcSettings(
        "id",
        "secret",
        GoogleOidcSettings.DEFAULT_ISSUER_URI,
        authTtl,
        connectTimeout,
        readTimeout);
  }
}
