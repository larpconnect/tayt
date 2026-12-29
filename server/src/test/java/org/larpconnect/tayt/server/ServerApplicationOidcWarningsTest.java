package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.slf4j.LoggerFactory;

final class ServerApplicationOidcWarningsTest {
  private final ServerApplication application = new ServerApplication();
  private Logger serverLogger;
  private ListAppender<ILoggingEvent> appender;

  @BeforeEach
  void setUp() {
    serverLogger = (Logger) LoggerFactory.getLogger(ServerApplication.class);
    appender = new ListAppender<>();
    appender.start();
    serverLogger.addAppender(appender);
  }

  @AfterEach
  void tearDown() {
    serverLogger.detachAppender(appender);
    appender.stop();
  }

  @Test
  void googleOidcSettings_bothEmptyAndDefaultIssuer_logsNoWarnings() {
    application.googleOidcSettings(oidcProperties("", "", "https://accounts.google.com"));

    assertThat(warnMessages()).isEmpty();
  }

  @Test
  void googleOidcSettings_bothConfiguredAndDefaultIssuer_logsNoWarnings() {
    application.googleOidcSettings(
        oidcProperties("client-id", "super-secret", "https://accounts.google.com"));

    assertThat(warnMessages()).isEmpty();
  }

  @Test
  void googleOidcSettings_onlyClientIdConfigured_logsPartialCredentialsWarning() {
    application.googleOidcSettings(
        oidcProperties("only-client-id", "", "https://accounts.google.com"));

    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("client-id")
        .contains("disabled");
  }

  @Test
  void googleOidcSettings_onlyClientSecretConfigured_logsWarningWithoutExposingSecret() {
    var secret = "never-log-this-secret-value";

    application.googleOidcSettings(oidcProperties("", secret, "https://accounts.google.com"));

    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("client-secret")
        .contains("disabled")
        .doesNotContain(secret);
  }

  @Test
  void googleOidcSettings_httpsIssuerOverride_logsIssuerOverrideWarning() {
    application.googleOidcSettings(
        oidcProperties("client-id", "client-secret", "https://oidc.example.org"));

    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("https://oidc.example.org")
        .doesNotContain("non-HTTPS");
  }

  @Test
  void googleOidcSettings_httpIssuerOverride_logsNonHttpsIssuerOverrideWarning() {
    application.googleOidcSettings(
        oidcProperties("client-id", "client-secret", "http://oidc-stub:9000"));

    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("non-HTTPS")
        .contains("http://oidc-stub:9000");
  }

  @Test
  void logAuthHttpConfigurationWarnings_mixedBaseUrls_warnsOnlyForNonLoopbackHttp() {
    application.logAuthHttpConfigurationWarnings(httpSettings("http://localhost:8080"));
    application.logAuthHttpConfigurationWarnings(httpSettings("http://127.0.0.1:8080"));
    application.logAuthHttpConfigurationWarnings(httpSettings("http://[::1]:8080"));
    application.logAuthHttpConfigurationWarnings(httpSettings("https://skein.example.com"));
    assertThat(warnMessages()).isEmpty();

    application.logAuthHttpConfigurationWarnings(httpSettings("http://skein.example.com"));
    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("event=auth.config.insecure_public_base_url")
        .contains("skein.example.com");
  }

  private static GoogleOidcProperties oidcProperties(
      String clientId, String clientSecret, String issuerUri) {
    return new GoogleOidcProperties(
        clientId,
        clientSecret,
        issuerUri,
        Duration.ofMinutes(10),
        Duration.ofSeconds(5),
        Duration.ofSeconds(5));
  }

  private static AuthHttpSettings httpSettings(String url) {
    return new AuthHttpSettings(
        URI.create(url), "tayt_session", Duration.ofHours(24), "tayt_oauth_state");
  }

  private List<String> warnMessages() {
    return appender.list.stream()
        .filter(event -> event.getLevel() == Level.WARN)
        .map(ILoggingEvent::getFormattedMessage)
        .toList();
  }
}
