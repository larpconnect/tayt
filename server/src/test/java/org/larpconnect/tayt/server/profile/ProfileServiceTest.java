package org.larpconnect.tayt.server.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResponse;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResult;
import org.larpconnect.tayt.api.profile.OptionalTextChange;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResponse;
import org.larpconnect.tayt.api.profile.ProfileResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.UserResourceTarget;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.OptionalTextMutation;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
final class ProfileServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
  private static final Instant EARLIER = Instant.parse("2026-12-26T10:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final String SESSION_TOKEN = "raw-session-secret-token";

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private AdminAuthRepository adminAuthRepository;
  @Mock private UserAccountRepository userAccountRepository;

  private Logger serviceLogger = (Logger) LoggerFactory.getLogger(DefaultProfileService.class);
  private ListAppender<ILoggingEvent> logAppender = new ListAppender<>();

  @BeforeEach
  void attachLogAppender() {
    serviceLogger = (Logger) LoggerFactory.getLogger(DefaultProfileService.class);
    logAppender = new ListAppender<>();
    logAppender.start();
    serviceLogger.addAppender(logAppender);
  }

  @AfterEach
  void detachLogAppender() {
    serviceLogger.detachAppender(logAppender);
    logAppender.stop();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   "})
  void allOperations_missingOrBlankSessionToken_returnUnauthorizedWithoutClearingCookie(
      @Nullable String rawToken) {
    var service = createService();
    var mutation = sampleMutation();

    assertThat(service.fetchProfile(rawToken, new UserResourceTarget.Me()))
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", false));
    assertThat(service.updateProfile(rawToken, new UserResourceTarget.Me(), mutation))
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", false));
    assertThat(service.completeOnboarding(rawToken, new UserResourceTarget.Me(), mutation))
        .isEqualTo(new CompleteOnboardingResult.Unauthorized("Authentication is required", false));
    verifyNoInteractions(adminAuthRepository, userAccountRepository);
  }

  @Test
  void allOperations_invalidOrExpiredSession_returnUnauthorizedWithClearCookie() {
    when(adminAuthRepository.findActiveSession(sessionHash(), NOW)).thenReturn(Optional.empty());
    var service = createService();
    var mutation = sampleMutation();

    assertThat(service.fetchProfile(SESSION_TOKEN, new UserResourceTarget.Me()))
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
    assertThat(service.updateProfile(SESSION_TOKEN, new UserResourceTarget.Me(), mutation))
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
    assertThat(service.completeOnboarding(SESSION_TOKEN, new UserResourceTarget.Me(), mutation))
        .isEqualTo(new CompleteOnboardingResult.Unauthorized("Authentication is required", true));
    verifyNoInteractions(userAccountRepository);
    assertNoPiiLogged();
  }

  @Test
  void fetchProfile_missingProfileRow_returnsUnauthorizedWithClearCookie() {
    var userId = uuidGenerator.nextUserId();
    stubActiveSession(userId);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.empty());

    var result = createService().fetchProfile(SESSION_TOKEN, new UserResourceTarget.Me());

    assertThat(result)
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
  }

  @Test
  void fetchProfile_meAndOwnPublicId_returnsCanonicalProfileFromRlsRepository() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    var record =
        new UserProfileRecord(
            userId,
            publicId,
            "Alice Vane",
            Optional.of("she/they"),
            Optional.of("Parlor larp.\nHappy to NPC."),
            NOW);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.of(record));
    var expected =
        new ProfileResult.Found(
            new ProfileResponse(
                "users/" + publicId.value() + "/profile",
                "Alice Vane",
                "she/they",
                "Parlor larp.\nHappy to NPC.",
                NOW));

    var service = createService();
    assertThat(service.fetchProfile(SESSION_TOKEN, new UserResourceTarget.Me()))
        .isEqualTo(expected);
    assertThat(service.fetchProfile(SESSION_TOKEN, new UserResourceTarget.ByPublicId(publicId)))
        .isEqualTo(expected);
    assertNoPiiLogged();
  }

  @Test
  void fetchProfile_otherUserPublicId_returnsForbiddenWithoutLeakingProfile() {
    var userId = uuidGenerator.nextUserId();
    var ownPublicId = uuidGenerator.nextPublicUserId();
    var otherPublicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, ownPublicId);

    var result =
        createService()
            .fetchProfile(SESSION_TOKEN, new UserResourceTarget.ByPublicId(otherPublicId));

    assertThat(result)
        .isEqualTo(
            new ProfileResult.Forbidden("You do not have permission to access this profile"));
    assertNoPiiLogged();
  }

  @Test
  void updateProfile_missingProfileRow_returnsUnauthorizedWithClearCookieWithoutMutating() {
    var userId = uuidGenerator.nextUserId();
    stubActiveSession(userId);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.empty());

    var missingProfile =
        createService().updateProfile(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());

    assertThat(missingProfile)
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
  }

  @Test
  void updateProfile_vanishedProfileAfterUpdate_returnsUnauthorizedWithClearCookie() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, publicId);
    when(userAccountRepository.updateProfile(userId, sampleCommand(), NOW))
        .thenReturn(Optional.empty());

    var vanished =
        createService().updateProfile(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());

    assertThat(vanished)
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
    verify(userAccountRepository, never()).findAccountById(any());
  }

  @Test
  void updateProfile_crossUserTarget_returnsForbiddenWithoutMutatingAnyPool() {
    var userId = uuidGenerator.nextUserId();
    var ownPublicId = uuidGenerator.nextPublicUserId();
    var otherPublicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, ownPublicId);

    var result =
        createService()
            .updateProfile(
                SESSION_TOKEN, new UserResourceTarget.ByPublicId(otherPublicId), sampleMutation());

    assertThat(result)
        .isEqualTo(
            new ProfileResult.Forbidden("You do not have permission to access this profile"));
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    assertNoPiiLogged();
  }

  @Test
  void updateProfile_meAndOwnPublicId_routesOnlyToPrimaryUserRepository() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, publicId);
    var updatedRecord =
        new UserProfileRecord(
            userId, publicId, "Rowan Vale", Optional.of("they/them"), Optional.empty(), NOW);
    when(userAccountRepository.updateProfile(userId, sampleCommand(), NOW))
        .thenReturn(Optional.of(updatedRecord));

    var service = createService();
    var byMe = service.updateProfile(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());
    var byId =
        service.updateProfile(
            SESSION_TOKEN, new UserResourceTarget.ByPublicId(publicId), sampleMutation());

    var expected =
        new ProfileResult.Found(
            new ProfileResponse(
                "users/" + publicId.value() + "/profile", "Rowan Vale", "they/them", null, NOW));
    assertThat(byMe).isEqualTo(expected);
    assertThat(byId).isEqualTo(expected);
    verify(userAccountRepository, never()).findAccountById(any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    assertNoPiiLogged();
  }

  @Test
  void completeOnboarding_missingProfileRow_returnsUnauthorizedWithClearCookieWithoutMutating() {
    var userId = uuidGenerator.nextUserId();
    stubActiveSession(userId);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.empty());

    var missingProfile =
        createService()
            .completeOnboarding(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());

    assertThat(missingProfile)
        .isEqualTo(new CompleteOnboardingResult.Unauthorized("Authentication is required", true));
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfileForCompletedOnboarding(any(), any(), any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
  }

  @Test
  void completeOnboarding_vanishedProfileDuringInitialCompletion_returnsUnauthorizedWithClear() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, publicId);
    when(userAccountRepository.updateProfileForCompletedOnboarding(userId, sampleCommand(), NOW))
        .thenReturn(Optional.empty());
    when(adminAuthRepository.completeOnboarding(userId, sampleCommand(), NOW))
        .thenReturn(Optional.empty());

    var vanished =
        createService()
            .completeOnboarding(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());

    assertThat(vanished)
        .isEqualTo(new CompleteOnboardingResult.Unauthorized("Authentication is required", true));
    verify(userAccountRepository, never()).findAccountById(any());
  }

  @Test
  void completeOnboarding_crossUserTarget_returnsForbiddenWithoutMutatingAnyPool() {
    var userId = uuidGenerator.nextUserId();
    var ownPublicId = uuidGenerator.nextPublicUserId();
    var otherPublicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, ownPublicId);

    var result =
        createService()
            .completeOnboarding(
                SESSION_TOKEN, new UserResourceTarget.ByPublicId(otherPublicId), sampleMutation());

    assertThat(result)
        .isEqualTo(
            new CompleteOnboardingResult.Forbidden(
                "You do not have permission to access this profile"));
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfileForCompletedOnboarding(any(), any(), any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    assertNoPiiLogged();
  }

  @Test
  void completeOnboarding_firstTimeOnboarding_callsAdminCompleteOnboardingOnce() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, publicId);
    var record =
        new UserProfileRecord(
            userId, publicId, "Rowan Vale", Optional.of("they/them"), Optional.empty(), NOW);
    when(userAccountRepository.updateProfileForCompletedOnboarding(userId, sampleCommand(), NOW))
        .thenReturn(Optional.empty());
    when(adminAuthRepository.completeOnboarding(userId, sampleCommand(), NOW))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(record, NOW)));

    var result =
        createService()
            .completeOnboarding(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());

    var expected =
        new CompleteOnboardingResult.Completed(
            new CompleteOnboardingResponse(
                new ProfileResponse(
                    "users/" + publicId.value() + "/profile", "Rowan Vale", "they/them", null, NOW),
                NOW));
    assertThat(result).isEqualTo(expected);
    verify(userAccountRepository).updateProfileForCompletedOnboarding(userId, sampleCommand(), NOW);
    verify(adminAuthRepository).completeOnboarding(userId, sampleCommand(), NOW);
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    assertNoPiiLogged();
  }

  @Test
  void completeOnboarding_postOnboardingReplay_updatesViaPrimaryUserRlsAndPreservesCompleteTime() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId);
    stubExistingProfile(userId, publicId);
    var record =
        new UserProfileRecord(
            userId, publicId, "Rowan Vale", Optional.of("they/them"), Optional.empty(), NOW);
    when(userAccountRepository.updateProfileForCompletedOnboarding(userId, sampleCommand(), NOW))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(record, EARLIER)));

    var service = createService();
    var byMe =
        service.completeOnboarding(SESSION_TOKEN, new UserResourceTarget.Me(), sampleMutation());
    var byId =
        service.completeOnboarding(
            SESSION_TOKEN, new UserResourceTarget.ByPublicId(publicId), sampleMutation());

    var expected =
        new CompleteOnboardingResult.Completed(
            new CompleteOnboardingResponse(
                new ProfileResponse(
                    "users/" + publicId.value() + "/profile", "Rowan Vale", "they/them", null, NOW),
                EARLIER));
    assertThat(byMe).isEqualTo(expected);
    assertThat(byId).isEqualTo(expected);
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    assertNoPiiLogged();
  }

  private ProfileService createService() {
    return DefaultProfileService.create(adminAuthRepository, userAccountRepository, FIXED_CLOCK);
  }

  private void stubActiveSession(UserId userId) {
    when(adminAuthRepository.findActiveSession(sessionHash(), NOW))
        .thenReturn(
            Optional.of(new UserSessionRecord(userId, NOW.minusSeconds(60), NOW.plusSeconds(600))));
  }

  private void stubExistingProfile(UserId userId, PublicUserId publicId) {
    when(userAccountRepository.findProfileById(userId))
        .thenReturn(
            Optional.of(
                new UserProfileRecord(
                    userId, publicId, "Alice Vane", Optional.empty(), Optional.empty(), EARLIER)));
  }

  private static byte[] sessionHash() {
    return TokenDigests.sha256(SESSION_TOKEN);
  }

  private static ProfileMutation sampleMutation() {
    return new ProfileMutation(
        Optional.of("Rowan Vale"),
        new OptionalTextChange.Set("they/them"),
        new OptionalTextChange.Clear());
  }

  private static ProfileUpdateCommand sampleCommand() {
    return new ProfileUpdateCommand(
        Optional.of("Rowan Vale"),
        new OptionalTextMutation.Set("they/them"),
        new OptionalTextMutation.Clear());
  }

  private void assertNoPiiLogged() {
    assertThat(logAppender.list)
        .allSatisfy(event ->
            assertThat(event.getFormattedMessage())
                .doesNotContain("Alice")
                .doesNotContain("Rowan")
                .doesNotContain("alice@example.org")
                .doesNotContain("she/they")
                .doesNotContain("they/them")
                .doesNotContain("Parlor")
                .doesNotContain(SESSION_TOKEN));
  }
}
