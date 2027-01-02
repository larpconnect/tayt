package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.larpconnect.tayt.api.auth.AuthenticatedUserResponse;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.auth.StudioRegistrationPolicyResponse;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
final class DefaultAuthSessionServiceTest {
  private static final URI ISSUER_URI = URI.create("https://accounts.google.com");

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private UserAccountRepository userAccountRepository;

  @Test
  void inspectSession_unauthenticatedPrincipal_skipsDatabaseAndPreservesStaleCookieFlag() {
    var configured =
        DefaultAuthSessionService.create(
            configuredSettings(), StudioRegistrationSettings.defaults(), userAccountRepository);
    var unconfigured =
        DefaultAuthSessionService.create(
            unconfiguredSettings(), StudioRegistrationSettings.defaults(), userAccountRepository);

    assertThat(configured.inspectSession(null, false))
        .isEqualTo(new SessionLookupResult.Unauthenticated(true, false));
    assertThat(configured.inspectSession(null, true))
        .isEqualTo(new SessionLookupResult.Unauthenticated(true, true));
    assertThat(unconfigured.inspectSession(null, false))
        .isEqualTo(new SessionLookupResult.Unauthenticated(false, false));
    verifyNoInteractions(userAccountRepository);
  }

  @Test
  void inspectSession_orphanedPrincipal_returnsUnauthenticatedWithClearCookie() {
    var principal = samplePrincipal();
    when(userAccountRepository.findAccountById(principal.userId())).thenReturn(Optional.empty());

    var result =
        DefaultAuthSessionService.create(
                configuredSettings(), StudioRegistrationSettings.defaults(), userAccountRepository)
            .inspectSession(principal, false);

    assertThat(result).isEqualTo(new SessionLookupResult.Unauthenticated(true, true));
  }

  @ParameterizedTest
  @CsvSource({
    "ADMIN_ONLY,     3, 1, false, false, 0, 0, false, false",
    "ADMIN_ONLY,     3, 1, true,  false, 0, 1, false, false",
    "ADMIN_ONLY,     3, 1, false, true,  5, 0, true,  false",
    "ADMIN_ONLY,     3, 1, true,  true,  3, 0, true,  false",
    "INVITE_ONLY,    3, 1, false, false, 0, 0, false, false",
    "INVITE_ONLY,    3, 1, true,  false, 0, 0, false, false",
    "INVITE_ONLY,    3, 1, false, true,  5, 0, true,  false",
    "INVITE_ONLY,    3, 1, true,  true,  3, 0, true,  false",
    "ADMIN_APPROVAL, 3, 1, false, false, 0, 0, false, false",
    "ADMIN_APPROVAL, 3, 1, true,  false, 0, 0, false, true",
    "ADMIN_APPROVAL, 3, 1, true,  false, 2, 0, false, true",
    "ADMIN_APPROVAL, 3, 1, true,  false, 0, 1, false, false",
    "ADMIN_APPROVAL, 3, 2, true,  false, 1, 1, false, true",
    "ADMIN_APPROVAL, 3, 2, true,  false, 2, 1, false, false",
    "ADMIN_APPROVAL, 3, 1, true,  false, 3, 0, false, false",
    "ADMIN_APPROVAL, 3, 1, true,  true,  0, 0, true,  false",
    "SELF_SERVE,     3, 1, false, false, 0, 0, false, false",
    "SELF_SERVE,     3, 1, true,  false, 0, 0, true,  false",
    "SELF_SERVE,     3, 1, true,  false, 2, 1, true,  false",
    "SELF_SERVE,     3, 1, true,  false, 3, 0, false, false",
    "SELF_SERVE,     2, 1, true,  true,  4, 0, true,  false"
  })
  void inspectSession_authenticatedPrincipal_projectsInstanceAdminAndStudioPolicyMatrix(
      StudioRegistrationMode mode,
      int maxOwnedStudiosPerUser,
      int maxOpenRequestsPerUser,
      boolean onboardingCompleted,
      boolean instanceAdmin,
      int ownedStudioCount,
      int openRequestCount,
      boolean expectedCanCreateStudio,
      boolean expectedCanRequestStudio) {
    var principal = samplePrincipal();
    var studioSettings =
        new StudioRegistrationSettings(
            mode,
            maxOwnedStudiosPerUser,
            maxOpenRequestsPerUser,
            StudioRegistrationSettings.DEFAULT_INVITE_TTL,
            3,
            1,
            1,
            1,
            1);
    when(userAccountRepository.findAccountById(principal.userId()))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    principal.userId(),
                    principal.publicId(),
                    "Alice",
                    "alice@example.com",
                    onboardingCompleted,
                    instanceAdmin,
                    ownedStudioCount,
                    openRequestCount)));

    var result =
        DefaultAuthSessionService.create(
                configuredSettings(), studioSettings, userAccountRepository)
            .inspectSession(principal, false);

    assertThat(result)
        .isEqualTo(
            new SessionLookupResult.Authenticated(
                true,
                new AuthenticatedUserResponse(
                    principal.publicId(),
                    "Alice",
                    "alice@example.com",
                    onboardingCompleted,
                    instanceAdmin),
                new StudioRegistrationPolicyResponse(
                    mode,
                    maxOwnedStudiosPerUser,
                    ownedStudioCount,
                    expectedCanCreateStudio,
                    maxOpenRequestsPerUser,
                    openRequestCount,
                    expectedCanRequestStudio)));
  }

  @Test
  void authFlowSupport_callbackBoundsRedirectAndProviderCacheErrors_behaveDeterministically() {
    assertThat(AuthFlowSupport.resolveCallbackRedirectUri(URI.create("https://tayt.example///")))
        .isEqualTo("https://tayt.example/api/auth/callback/google");
    assertThat(AuthFlowSupport.exceedsCallbackBounds("c", "s", null, null)).isFalse();
    assertThat(AuthFlowSupport.exceedsCallbackBounds("c".repeat(2049), "s", null, null)).isTrue();
    assertThat(AuthFlowSupport.exceedsCallbackBounds("c", "s".repeat(513), null, null)).isTrue();
    assertThat(AuthFlowSupport.exceedsCallbackBounds(null, "s", "e".repeat(129), null)).isTrue();
    assertThat(AuthFlowSupport.exceedsCallbackBounds(null, "s", "err", "d".repeat(1025))).isTrue();

    var record =
        new OauthProviderRecord(
            uuidGenerator.nextEntityId(), "google", "https://accounts.google.com", "Google", true);
    assertThat(
            AuthFlowSupport.requireResolvedProvider(new OauthProviderResolution.Resolved(record)))
        .isEqualTo(record);

    var mismatchEx =
        captureExecutionException(() ->
            AuthFlowSupport.requireResolvedProvider(
                new OauthProviderResolution.IssuerMismatch("https://a", "https://b")));
    assertThat(AuthFlowSupport.mapProviderCacheFailure(mismatchEx))
        .isEqualTo(new OauthProviderResolution.IssuerMismatch("https://a", "https://b"));

    var unavailableEx =
        captureExecutionException(() ->
            AuthFlowSupport.requireResolvedProvider(new OauthProviderResolution.Unavailable()));
    assertThat(AuthFlowSupport.mapProviderCacheFailure(unavailableEx))
        .isEqualTo(new OauthProviderResolution.Unavailable());

    var runtimeEx = new ExecutionException(new IllegalArgumentException("boom"));
    assertThatThrownBy(() -> AuthFlowSupport.mapProviderCacheFailure(runtimeEx))
        .isInstanceOf(IllegalArgumentException.class);
    var checkedEx = new ExecutionException(new Exception("checked"));
    assertThatThrownBy(() -> AuthFlowSupport.mapProviderCacheFailure(checkedEx))
        .isInstanceOf(IllegalStateException.class);
  }

  private static ExecutionException captureExecutionException(Runnable runnable) {
    try {
      runnable.run();
      throw new AssertionError("Expected exception");
    } catch (RuntimeException ex) {
      return new ExecutionException(ex);
    }
  }

  private TaytAuthenticatedPrincipal samplePrincipal() {
    return new TaytAuthenticatedPrincipal(
        uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
  }

  private static GoogleOidcSettings configuredSettings() {
    return new GoogleOidcSettings(
        "client-id",
        "client-secret",
        ISSUER_URI,
        Duration.ofMinutes(10),
        Duration.ofSeconds(5),
        Duration.ofSeconds(5));
  }

  private static GoogleOidcSettings unconfiguredSettings() {
    return new GoogleOidcSettings(
        "", "", ISSUER_URI, Duration.ofMinutes(10), Duration.ofSeconds(5), Duration.ofSeconds(5));
  }
}
