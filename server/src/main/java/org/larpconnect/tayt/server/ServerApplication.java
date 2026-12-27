package org.larpconnect.tayt.server;

import com.google.common.net.InetAddresses;
import java.nio.file.Path;
import java.time.Clock;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.database.DatabaseModuleConfiguration;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.AuthExpiredRecordCleanupJob;
import org.larpconnect.tayt.server.auth.DefaultAuthSessionService;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcIdTokenVerifier;
import org.larpconnect.tayt.server.health.DrainFileHealthIndicator;
import org.larpconnect.tayt.server.profile.DefaultProfileService;
import org.larpconnect.tayt.server.profile.DefaultPronounPresetService;
import org.larpconnect.tayt.server.security.TaytSecurityConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Spring Boot module composition root and application entry point for the Tayt server. */
@SpringBootApplication(proxyBeanMethods = false)
@EnableResilientMethods(proxyTargetClass = false)
@EnableScheduling
@Import({
  ApiModuleConfiguration.class,
  DatabaseModuleConfiguration.class,
  TaytSecurityConfiguration.class
})
public final class ServerApplication {
  private final Logger logger = LoggerFactory.getLogger(ServerApplication.class);

  /**
   * Launches the Tayt server application.
   *
   * @param args command-line arguments forwarded to Spring Boot
   */
  public static void main(String[] args) {
    SpringApplication.run(ServerApplication.class, args);
  }

  /**
   * Registers the {@link DrainFileHealthIndicator} watching the configured drain sentinel file.
   *
   * @param drainFilePath filesystem path of the drain sentinel file
   * @return configured {@link DrainFileHealthIndicator} bean
   */
  @Bean
  public DrainFileHealthIndicator drainFileHealthIndicator(
      @Value("${tayt.health.drain-file:/tmp/tayt-drain}") String drainFilePath) {
    return DrainFileHealthIndicator.create(Path.of(drainFilePath));
  }

  /**
   * Registers the system UTC {@link Clock} governing OIDC token validation and session expiry.
   *
   * @return UTC system clock
   */
  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }

  /**
   * Registers the system {@link OpaqueTokenGenerator} for cryptographic state, nonce, PKCE
   * verifier, and browser session tokens.
   *
   * @return configured {@link OpaqueTokenGenerator}
   */
  @Bean
  public OpaqueTokenGenerator opaqueTokenGenerator() {
    return OpaqueTokenGenerator.system();
  }

  /**
   * Binds immutable Google OIDC settings from {@code tayt.auth.google.*} properties.
   *
   * @param clientId optional Google OAuth client ID
   * @param clientSecret optional Google OAuth client secret
   * @param issuerUri OIDC issuer URI (blank falls back to Google's canonical issuer)
   * @param authorizationRequestTtl lifetime for single-use authorization handshake rows
   * @param httpConnectTimeout outbound OIDC HTTP connect timeout
   * @param httpReadTimeout outbound OIDC HTTP read timeout
   * @return immutable {@link GoogleOidcSettings}
   */
  @Bean
  public GoogleOidcSettings googleOidcSettings(
      @Value("${tayt.auth.google.client-id:}") String clientId,
      @Value("${tayt.auth.google.client-secret:}") String clientSecret,
      @Value("${tayt.auth.google.issuer-uri:https://accounts.google.com}") String issuerUri,
      @Value("${tayt.auth.google.authorization-request-ttl:PT10M}") String authorizationRequestTtl,
      @Value("${tayt.auth.google.http-connect-timeout:PT5S}") String httpConnectTimeout,
      @Value("${tayt.auth.google.http-read-timeout:PT5S}") String httpReadTimeout) {
    var parsedIssuerUri = GoogleOidcSettings.parseIssuerUri(issuerUri);
    var parsedRequestTtl = GoogleOidcSettings.parseAuthorizationRequestTtl(authorizationRequestTtl);
    var parsedConnectTimeout = GoogleOidcSettings.parseHttpConnectTimeout(httpConnectTimeout);
    var parsedReadTimeout = GoogleOidcSettings.parseHttpReadTimeout(httpReadTimeout);
    var settings =
        new GoogleOidcSettings(
            clientId,
            clientSecret,
            parsedIssuerUri,
            parsedRequestTtl,
            parsedConnectTimeout,
            parsedReadTimeout);
    logOidcConfigurationWarnings(settings);
    return settings;
  }

  void logOidcConfigurationWarnings(GoogleOidcSettings settings) {
    if (settings.hasPartialCredentials()) {
      var configuredKey = settings.clientId().isBlank() ? "client-secret" : "client-id";
      logger.warn(
          "Google OIDC sign-in is disabled because only {} is configured; set both"
              + " tayt.auth.google.client-id and tayt.auth.google.client-secret to enable it",
          configuredKey);
    }
    if (!GoogleOidcSettings.DEFAULT_ISSUER_URI.equals(settings.issuerUri())) {
      if (!"https".equalsIgnoreCase(settings.issuerUri().getScheme())) {
        logger.warn(
            "Google OIDC issuer URI is overridden to non-HTTPS URI {} (default is {})",
            settings.issuerUri(),
            GoogleOidcSettings.DEFAULT_ISSUER_URI);
      } else {
        logger.warn(
            "Google OIDC issuer URI is overridden to {} (default is {})",
            settings.issuerUri(),
            GoogleOidcSettings.DEFAULT_ISSUER_URI);
      }
    }
  }

  /**
   * Registers the lazy {@link OidcDiscoveryClient}.
   *
   * @param settings immutable Google OIDC settings
   * @return configured {@link OidcDiscoveryClient}
   */
  @Bean
  public OidcDiscoveryClient oidcDiscoveryClient(GoogleOidcSettings settings) {
    return OidcDiscoveryClient.create(settings);
  }

  /**
   * Registers the timeout-bounded {@link GoogleOidcClient} for authorization code exchange.
   *
   * @param settings immutable Google OIDC settings
   * @return configured {@link GoogleOidcClient}
   */
  @Bean
  public GoogleOidcClient googleOidcClient(GoogleOidcSettings settings) {
    return GoogleOidcClient.create(settings);
  }

  /**
   * Registers the {@link OidcIdTokenVerifier} validating RS256 JWKS signatures and OIDC claims.
   *
   * @param settings immutable Google OIDC settings
   * @param clock UTC clock
   * @return configured {@link OidcIdTokenVerifier}
   */
  @Bean
  public OidcIdTokenVerifier oidcIdTokenVerifier(GoogleOidcSettings settings, Clock clock) {
    return OidcIdTokenVerifier.create(settings, clock);
  }

  /**
   * Registers the {@link AuthSessionService} projecting {@code @AuthenticationPrincipal} snapshots
   * for {@code GET /api/auth/session}.
   *
   * @param settings immutable Google OIDC settings
   * @param authHttpSettings immutable HTTP authentication settings from {@code :api}
   * @param userAccountRepository {@code tayt_user} RLS account repository
   * @return configured {@link AuthSessionService}
   */
  @Bean
  public AuthSessionService authSessionService(
      GoogleOidcSettings settings,
      AuthHttpSettings authHttpSettings,
      UserAccountRepository userAccountRepository) {
    logAuthHttpConfigurationWarnings(authHttpSettings);
    return DefaultAuthSessionService.create(settings, userAccountRepository);
  }

  /**
   * Registers the shared request-path {@link AdminAuthBulkhead} bounding {@code tayt_admin}
   * concurrency strictly below the 5-connection {@code adminDataSource} pool.
   *
   * @param adminAuthRepository {@code tayt_admin} auth repository
   * @return configured {@link AdminAuthBulkhead}
   */
  @Bean
  public AdminAuthBulkhead adminAuthBulkhead(AdminAuthRepository adminAuthRepository) {
    return AdminAuthBulkhead.create(adminAuthRepository);
  }

  /**
   * Registers the {@link ProfileService} bridging {@code :api} singleton Profile and onboarding
   * controllers with dual-schema {@code :database} repositories.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead for onboarding completion
   * @param userAccountRepository {@code tayt_user} RLS account and profile repository
   * @param clock UTC clock
   * @return configured {@link ProfileService}
   */
  @Bean
  public ProfileService profileService(
      AdminAuthBulkhead adminAuthBulkhead,
      UserAccountRepository userAccountRepository,
      Clock clock) {
    return DefaultProfileService.create(adminAuthBulkhead, userAccountRepository, clock);
  }

  /**
   * Registers the {@link PronounPresetService} serving curated {@code tayt_admin.pronoun_presets}
   * rows backed by a bounded Caffeine cache.
   *
   * @param pronounPresetRepository {@code tayt_user} read-only pronoun preset repository
   * @return configured {@link PronounPresetService}
   */
  @Bean
  public PronounPresetService pronounPresetService(
      PronounPresetRepository pronounPresetRepository) {
    return DefaultPronounPresetService.create(pronounPresetRepository);
  }

  /**
   * Registers the bounded background {@link AuthExpiredRecordCleanupJob} pruning expired OAuth
   * handshake rows and sessions outside request paths.
   *
   * @param adminAuthRepository {@code tayt_admin} auth repository
   * @param clock UTC clock
   * @return configured {@link AuthExpiredRecordCleanupJob}
   */
  @Bean
  public AuthExpiredRecordCleanupJob authExpiredRecordCleanupJob(
      AdminAuthRepository adminAuthRepository, Clock clock) {
    return AuthExpiredRecordCleanupJob.create(adminAuthRepository, clock);
  }

  void logAuthHttpConfigurationWarnings(AuthHttpSettings authHttpSettings) {
    var baseUrl = authHttpSettings.publicBaseUrl();
    if ("http".equalsIgnoreCase(baseUrl.getScheme()) && !isLoopbackHost(baseUrl.getHost())) {
      logger.warn("event=auth.config.insecure_public_base_url host={}", baseUrl.getHost());
    }
  }

  private static boolean isLoopbackHost(String host) {
    var normalized =
        host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    if ("localhost".equalsIgnoreCase(normalized)) {
      return true;
    }
    return InetAddresses.isInetAddress(normalized)
        && InetAddresses.forString(normalized).isLoopbackAddress();
  }
}
