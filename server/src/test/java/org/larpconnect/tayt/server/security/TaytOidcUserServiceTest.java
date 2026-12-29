package org.larpconnect.tayt.server.security;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcProviderMetadata;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;

@ExtendWith(MockitoExtension.class)
final class TaytOidcUserServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-29T03:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final URI ISSUER = URI.create("https://accounts.google.com");
  private static final OidcProviderMetadata METADATA =
      new OidcProviderMetadata(
          ISSUER.toString(),
          URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
          URI.create("https://oauth2.googleapis.com/token"),
          URI.create("https://www.googleapis.com/oauth2/v3/certs"));
  private static final GoogleOidcSettings OIDC_SETTINGS =
      new GoogleOidcSettings(
          "client-id",
          "client-secret",
          ISSUER,
          Duration.ofMinutes(10),
          Duration.ofSeconds(5),
          Duration.ofSeconds(5));
  private static final AuthHttpSettings HTTP_SETTINGS =
      new AuthHttpSettings(
          URI.create("https://tayt.example"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private AdminAuthBulkhead adminAuthBulkhead;
  @Mock private OpaqueTokenGenerator tokenGenerator;
  private ListAppender<ILoggingEvent> logAppender = new ListAppender<>();

  @BeforeEach
  void attachLogAppender() {
    logAppender = new ListAppender<>();
    logAppender.start();
    serviceLogger().addAppender(logAppender);
  }

  @AfterEach
  void detachLogAppender() {
    serviceLogger().detachAppender(logAppender);
    logAppender.stop();
  }

  @Test
  void loadUser_bootstrapEmailGrantedInTx2_invokesBulkheadOnceAndLogsPublicIdWithoutPii() {
    var providerId = uuidGenerator.nextEntityId();
    var userId = uuidGenerator.nextUserId();
    var publicUserId = uuidGenerator.nextPublicUserId();
    var bootstrapSettings =
        AdminBootstrapSettings.fromRawEmails(ImmutableList.of("FOUNDER@example.org"));
    var userService =
        TaytOidcUserService.create(
            adminAuthBulkhead, HTTP_SETTINGS, bootstrapSettings, tokenGenerator, FIXED_CLOCK);
    when(tokenGenerator.nextToken()).thenReturn("raw-session-token");
    when(adminAuthBulkhead.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenReturn(new OidcProvisionOutcome.Provisioned(userId, publicUserId, true));

    var oidcUser =
        (TaytOidcUser)
            userService.loadUser(
                new OidcUserRequest(
                    googleRegistration(providerId),
                    dummyAccessToken(),
                    idToken("founder@example.org")));

    assertThat(oidcUser.principal().userId()).isEqualTo(userId);
    assertThat(oidcUser.principal().publicId()).isEqualTo(publicUserId);
    verify(adminAuthBulkhead)
        .provisionOrResolveOidcUserAndCreateSession(
            argThat(req ->
                req.providerId().equals(providerId)
                    && req.email().equals("founder@example.org")
                    && req.grantInstanceAdminIfVerifiedEmailMatches()));
    verifyNoMoreInteractions(adminAuthBulkhead);
    assertThat(logAppender.list)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .isEqualTo(
                  "event=admin.bootstrap.login_granted user_public_id=" + publicUserId.value())
              .doesNotContain("founder@example.org")
              .doesNotContain(userId.value().toString());
        });
  }

  @Test
  void loadUser_alreadyAdminOrNonBootstrapEmail_invokesBulkheadOnceWithoutGrantLog() {
    var providerId = uuidGenerator.nextEntityId();
    var adminUserId = uuidGenerator.nextUserId();
    var adminPublicId = uuidGenerator.nextPublicUserId();
    var regularUserId = uuidGenerator.nextUserId();
    var regularPublicId = uuidGenerator.nextPublicUserId();
    var bootstrapSettings =
        AdminBootstrapSettings.fromRawEmails(ImmutableList.of("founder@example.org"));
    var userService =
        TaytOidcUserService.create(
            adminAuthBulkhead, HTTP_SETTINGS, bootstrapSettings, tokenGenerator, FIXED_CLOCK);
    when(tokenGenerator.nextToken()).thenReturn("raw-sess-admin", "raw-sess-regular");
    when(adminAuthBulkhead.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenReturn(new OidcProvisionOutcome.Provisioned(adminUserId, adminPublicId, false))
        .thenReturn(new OidcProvisionOutcome.Provisioned(regularUserId, regularPublicId, false));

    var reg = googleRegistration(providerId);
    userService.loadUser(
        new OidcUserRequest(reg, dummyAccessToken(), idToken("FOUNDER@example.org")));
    userService.loadUser(
        new OidcUserRequest(reg, dummyAccessToken(), idToken("regular@example.org")));

    verify(adminAuthBulkhead)
        .provisionOrResolveOidcUserAndCreateSession(
            argThat(req ->
                req.email().equals("founder@example.org")
                    && req.grantInstanceAdminIfVerifiedEmailMatches()));
    verify(adminAuthBulkhead)
        .provisionOrResolveOidcUserAndCreateSession(
            argThat(req ->
                req.email().equals("regular@example.org")
                    && !req.grantInstanceAdminIfVerifiedEmailMatches()));
    verifyNoMoreInteractions(adminAuthBulkhead);
    assertThat(logAppender.list).isEmpty();
  }

  private static ClientRegistration googleRegistration(EntityId providerId) {
    var initiator = mock(GoogleLoginInitiator.class);
    when(initiator.prepareCallback())
        .thenReturn(new GoogleLoginPreparation.Prepared(providerId, METADATA));
    return requireNonNull(
        LazyGoogleClientRegistrationRepository.create(OIDC_SETTINGS, HTTP_SETTINGS, initiator)
            .findByRegistrationId("google"));
  }

  private static OAuth2AccessToken dummyAccessToken() {
    return new OAuth2AccessToken(
        OAuth2AccessToken.TokenType.BEARER, "discarded", NOW, NOW.plusSeconds(60));
  }

  private static OidcIdToken idToken(String email) {
    return new OidcIdToken(
        "jwt-token",
        NOW,
        NOW.plusSeconds(300),
        Map.of("sub", "sub-1", "email", email, "email_verified", true, "name", "Ada"));
  }

  private static Logger serviceLogger() {
    return (Logger) LoggerFactory.getLogger(TaytOidcUserService.class);
  }
}
