package org.larpconnect.tayt.server;

import com.google.common.net.InetAddresses;
import java.time.Clock;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.DatabaseModuleConfiguration;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.AuthExpiredRecordCleanupJob;
import org.larpconnect.tayt.server.auth.DefaultAuthSessionService;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcIdTokenVerifier;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.larpconnect.tayt.server.health.DrainFileHealthIndicator;
import org.larpconnect.tayt.server.profile.DefaultProfileService;
import org.larpconnect.tayt.server.profile.DefaultPronounPresetService;
import org.larpconnect.tayt.server.security.TaytSecurityConfiguration;
import org.larpconnect.tayt.server.studio.DefaultStudioInviteService;
import org.larpconnect.tayt.server.studio.DefaultStudioService;
import org.larpconnect.tayt.server.studio.InstanceAdminBootstrapService;
import org.larpconnect.tayt.server.studio.StudioCreateBulkhead;
import org.larpconnect.tayt.server.studio.StudioInviteBulkhead;
import org.larpconnect.tayt.server.studio.StudioInviteInspectBulkhead;
import org.larpconnect.tayt.server.studio.StudioReadBulkhead;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Spring Boot module composition root and application entry point for the Tayt server. */
@SpringBootApplication(proxyBeanMethods = false)
@EnableResilientMethods(proxyTargetClass = false)
@EnableScheduling
@EnableConfigurationProperties({
  HealthProperties.class,
  GoogleOidcProperties.class,
  AdminProperties.class,
  StudioProperties.class
})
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
   * Registers the fail-closed {@link ConfigurationStartupGuard} validating explicit external
   * config/secret paths, forbidden migration/superuser keys, and bulkhead concurrency ceilings.
   *
   * @param environment Spring configurable environment
   * @param databaseSettings validated dual-pool database settings
   * @return configured {@link ConfigurationStartupGuard}
   */
  @Bean
  ConfigurationStartupGuard configurationStartupGuard(
      ConfigurableEnvironment environment, DatabaseConnectionSettings databaseSettings) {
    return ConfigurationStartupGuard.create(environment, databaseSettings);
  }

  /**
   * Registers the {@link DrainFileHealthIndicator} watching the configured drain sentinel file.
   *
   * @param properties bound {@code tayt.health.*} properties
   * @return configured {@link DrainFileHealthIndicator} bean
   */
  @Bean
  public DrainFileHealthIndicator drainFileHealthIndicator(HealthProperties properties) {
    return DrainFileHealthIndicator.create(properties.drainFilePath());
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
   * Projects bound {@code tayt.admin.*} properties into immutable {@link AdminBootstrapSettings}.
   *
   * @param properties bound {@code tayt.admin.*} properties
   * @return immutable validated {@link AdminBootstrapSettings}
   */
  @Bean
  public AdminBootstrapSettings adminBootstrapSettings(AdminProperties properties) {
    return properties.toAdminBootstrapSettings();
  }

  /**
   * Projects bound {@code tayt.studios.*} properties into immutable {@link
   * StudioRegistrationSettings}.
   *
   * @param properties bound {@code tayt.studios.*} properties
   * @return immutable validated {@link StudioRegistrationSettings}
   */
  @Bean
  public StudioRegistrationSettings studioRegistrationSettings(StudioProperties properties) {
    return properties.toStudioRegistrationSettings();
  }

  /**
   * Projects bound {@code tayt.auth.google.*} properties into immutable {@link GoogleOidcSettings}.
   *
   * @param properties bound {@code tayt.auth.google.*} properties
   * @return immutable validated {@link GoogleOidcSettings}
   */
  @Bean
  public GoogleOidcSettings googleOidcSettings(GoogleOidcProperties properties) {
    var settings = properties.toGoogleOidcSettings();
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
   * and Studio registration policy metadata for {@code GET /api/auth/session}.
   *
   * @param settings immutable Google OIDC settings
   * @param studioRegistrationSettings validated Studio registration settings
   * @param authHttpSettings immutable HTTP authentication settings from {@code :api}
   * @param userAccountRepository {@code tayt_user} RLS account repository
   * @return configured {@link AuthSessionService}
   */
  @Bean
  public AuthSessionService authSessionService(
      GoogleOidcSettings settings,
      StudioRegistrationSettings studioRegistrationSettings,
      AuthHttpSettings authHttpSettings,
      UserAccountRepository userAccountRepository) {
    logAuthHttpConfigurationWarnings(authHttpSettings);
    return DefaultAuthSessionService.create(
        settings, studioRegistrationSettings, userAccountRepository);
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
   * Registers the {@link InstanceAdminBootstrapService} reconciling {@code
   * tayt.admin.bootstrap-emails} at server startup.
   *
   * @param adminBootstrapSettings validated bootstrap email settings
   * @param instanceAdminRepository {@code tayt_admin.instance_admins} repository
   * @param clock UTC clock
   * @return configured {@link InstanceAdminBootstrapService}
   */
  @Bean
  public InstanceAdminBootstrapService instanceAdminBootstrapService(
      AdminBootstrapSettings adminBootstrapSettings,
      InstanceAdminRepository instanceAdminRepository,
      Clock clock) {
    return InstanceAdminBootstrapService.create(
        adminBootstrapSettings, instanceAdminRepository, clock);
  }

  /**
   * Registers the startup {@link ApplicationRunner} triggering idempotent bootstrap reconciliation.
   *
   * @param instanceAdminBootstrapService Instance Admin bootstrap reconciler
   * @return configured {@link ApplicationRunner}
   */
  @Bean
  public ApplicationRunner instanceAdminBootstrapRunner(
      InstanceAdminBootstrapService instanceAdminBootstrapService) {
    return ignoredArgs -> instanceAdminBootstrapService.reconcileAtStartup();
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
   * Registers the shared {@link StudioReadBulkhead} bounding {@code GET /api/v1/studios} and {@code
   * GET /api/v1/studios/{studio}} reads behind one class-level {@code @ConcurrencyLimit} permit
   * pool on {@code tayt_user}.
   *
   * @param studioRepository dual-pool Studio repository
   * @return configured {@link StudioReadBulkhead}
   */
  @Bean
  public StudioReadBulkhead studioReadBulkhead(StudioRepository studioRepository) {
    return StudioReadBulkhead.create(studioRepository);
  }

  /**
   * Registers the {@link StudioCreateBulkhead} bounding {@code POST /api/v1/studios} writes
   * strictly below {@link AdminAuthBulkhead} so bursty Studio creation cannot starve session
   * lookups, OIDC logins/callbacks, or logout revocations.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead
   * @param studioRepository dual-pool Studio repository
   * @return configured {@link StudioCreateBulkhead}
   */
  @Bean
  public StudioCreateBulkhead studioCreateBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioRepository studioRepository) {
    return StudioCreateBulkhead.create(adminAuthBulkhead, studioRepository);
  }

  /**
   * Registers the {@link StudioService} bridging {@code :api} Studio endpoints with class-level
   * {@link StudioCreateBulkhead} and {@link StudioReadBulkhead} protection.
   *
   * @param studioCreateBulkhead creation sub-bulkhead guarding {@code POST /api/v1/studios}
   * @param studioReadBulkhead shared read bulkhead guarding {@code GET /api/v1/studios*}
   * @param studioRegistrationSettings validated Studio registration settings
   * @param uuidGenerator RFC 9562 UUIDv7/UUIDv4 generator
   * @param clock UTC clock
   * @return configured {@link StudioService}
   */
  @Bean
  public StudioService studioService(
      StudioCreateBulkhead studioCreateBulkhead,
      StudioReadBulkhead studioReadBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      UuidGenerator uuidGenerator,
      Clock clock) {
    return DefaultStudioService.create(
        studioCreateBulkhead, studioReadBulkhead, studioRegistrationSettings, uuidGenerator, clock);
  }

  /**
   * Registers the {@link StudioInviteBulkhead} bounding Instance Admin {@code POST/GET
   * /api/v1/studioInvites} and {@code :revoke} operations strictly below {@link AdminAuthBulkhead}.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead
   * @param studioInviteRepository {@code tayt_admin} Studio invite repository
   * @return configured {@link StudioInviteBulkhead}
   */
  @Bean
  public StudioInviteBulkhead studioInviteBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    return StudioInviteBulkhead.create(adminAuthBulkhead, studioInviteRepository);
  }

  /**
   * Registers the {@link StudioInviteInspectBulkhead} bounding user-facing {@code POST
   * /api/v1/studioInvites:inspect} calls strictly below {@link AdminAuthBulkhead} and isolated from
   * Instance Admin invite management.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead
   * @param studioInviteRepository {@code tayt_admin} Studio invite repository
   * @return configured {@link StudioInviteInspectBulkhead}
   */
  @Bean
  public StudioInviteInspectBulkhead studioInviteInspectBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    return StudioInviteInspectBulkhead.create(adminAuthBulkhead, studioInviteRepository);
  }

  /**
   * Registers the {@link StudioInviteService} bridging {@code :api} Studio invite endpoints with
   * isolated {@link StudioInviteBulkhead} and {@link StudioInviteInspectBulkhead} protection.
   *
   * @param studioInviteBulkhead admin invite sub-bulkhead guarding {@code /api/v1/studioInvites}
   *     and {@code :revoke}
   * @param studioInviteInspectBulkhead inspect sub-bulkhead guarding {@code :inspect}
   * @param studioRegistrationSettings validated Studio registration settings providing invite TTL
   * @param opaqueTokenGenerator 256-bit random Base64URL token generator
   * @param uuidGenerator RFC 9562 UUIDv7 generator
   * @param clock UTC clock
   * @return configured {@link StudioInviteService}
   */
  @Bean
  public StudioInviteService studioInviteService(
      StudioInviteBulkhead studioInviteBulkhead,
      StudioInviteInspectBulkhead studioInviteInspectBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      OpaqueTokenGenerator opaqueTokenGenerator,
      UuidGenerator uuidGenerator,
      Clock clock) {
    return DefaultStudioInviteService.create(
        studioInviteBulkhead,
        studioInviteInspectBulkhead,
        studioRegistrationSettings,
        opaqueTokenGenerator,
        uuidGenerator,
        clock);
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
