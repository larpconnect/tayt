package org.larpconnect.tayt.server.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResponse;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResult;
import org.larpconnect.tayt.api.profile.OptionalTextChange;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResponse;
import org.larpconnect.tayt.api.profile.ProfileResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.UserResourceTarget;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.OptionalTextMutation;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
final class ProfileServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
  private static final Instant EARLIER = Instant.parse("2026-12-26T10:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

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

  @Test
  void fetchProfile_missingProfileRow_returnsUnauthorizedWithClearCookie() {
    var principal = samplePrincipal();
    when(userAccountRepository.findProfileById(principal.userId())).thenReturn(Optional.empty());

    var result = createService().fetchProfile(principal, new UserResourceTarget.Me());

    assertThat(result)
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
  }

  @Test
  void fetchProfile_meAndOwnPublicId_returnsCanonicalProfileFromRlsRepository() {
    var principal = samplePrincipal();
    var record =
        new UserProfileRecord(
            principal.userId(),
            principal.publicId(),
            "Alice Vane",
            Optional.of("she/they"),
            Optional.of("Parlor larp.\nHappy to NPC."),
            NOW);
    when(userAccountRepository.findProfileById(principal.userId())).thenReturn(Optional.of(record));
    var expected =
        new ProfileResult.Found(
            new ProfileResponse(
                "users/" + principal.publicId().value() + "/profile",
                "Alice Vane",
                "she/they",
                "Parlor larp.\nHappy to NPC.",
                NOW));

    var service = createService();
    assertThat(service.fetchProfile(principal, new UserResourceTarget.Me())).isEqualTo(expected);
    assertThat(
            service.fetchProfile(
                principal, new UserResourceTarget.ByPublicId(principal.publicId())))
        .isEqualTo(expected);
    assertNoPiiLogged();
  }

  @Test
  void fetchProfile_otherUserPublicId_returnsForbiddenWithoutQueryingRepository() {
    var principal = samplePrincipal();
    var otherPublicId = uuidGenerator.nextPublicUserId();

    var result =
        createService().fetchProfile(principal, new UserResourceTarget.ByPublicId(otherPublicId));

    assertThat(result)
        .isEqualTo(
            new ProfileResult.Forbidden("You do not have permission to access this profile"));
    verify(userAccountRepository, never()).findProfileById(any());
    assertNoPiiLogged();
  }

  @Test
  void updateProfile_vanishedProfileAfterUpdate_returnsUnauthorizedWithClearCookie() {
    var principal = samplePrincipal();
    when(userAccountRepository.updateProfile(principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.empty());

    var vanished =
        createService().updateProfile(principal, new UserResourceTarget.Me(), sampleMutation());

    assertThat(vanished)
        .isEqualTo(new ProfileResult.Unauthorized("Authentication is required", true));
    verify(userAccountRepository, never()).findAccountById(any());
  }

  @Test
  void updateProfile_crossUserTarget_returnsForbiddenWithoutMutatingAnyPool() {
    var principal = samplePrincipal();
    var otherPublicId = uuidGenerator.nextPublicUserId();

    var result =
        createService()
            .updateProfile(
                principal, new UserResourceTarget.ByPublicId(otherPublicId), sampleMutation());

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
    var principal = samplePrincipal();
    var updatedRecord =
        new UserProfileRecord(
            principal.userId(),
            principal.publicId(),
            "Rowan Vale",
            Optional.of("they/them"),
            Optional.empty(),
            NOW);
    when(userAccountRepository.updateProfile(principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.of(updatedRecord));

    var service = createService();
    var byMe = service.updateProfile(principal, new UserResourceTarget.Me(), sampleMutation());
    var byId =
        service.updateProfile(
            principal, new UserResourceTarget.ByPublicId(principal.publicId()), sampleMutation());

    var expected =
        new ProfileResult.Found(
            new ProfileResponse(
                "users/" + principal.publicId().value() + "/profile",
                "Rowan Vale",
                "they/them",
                null,
                NOW));
    assertThat(byMe).isEqualTo(expected);
    assertThat(byId).isEqualTo(expected);
    verify(userAccountRepository, never()).findAccountById(any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    assertNoPiiLogged();
  }

  @Test
  void completeOnboarding_vanishedProfileDuringInitialCompletion_returnsUnauthorizedWithClear() {
    var principal = samplePrincipal();
    when(userAccountRepository.updateProfileForCompletedOnboarding(
            principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.empty());
    when(adminAuthRepository.completeOnboarding(principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.empty());

    var vanished =
        createService()
            .completeOnboarding(principal, new UserResourceTarget.Me(), sampleMutation());

    assertThat(vanished)
        .isEqualTo(new CompleteOnboardingResult.Unauthorized("Authentication is required", true));
    verify(userAccountRepository, never()).findAccountById(any());
  }

  @Test
  void completeOnboarding_crossUserTarget_returnsForbiddenWithoutMutatingAnyPool() {
    var principal = samplePrincipal();
    var otherPublicId = uuidGenerator.nextPublicUserId();

    var result =
        createService()
            .completeOnboarding(
                principal, new UserResourceTarget.ByPublicId(otherPublicId), sampleMutation());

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
    var principal = samplePrincipal();
    var record =
        new UserProfileRecord(
            principal.userId(),
            principal.publicId(),
            "Rowan Vale",
            Optional.of("they/them"),
            Optional.empty(),
            NOW);
    when(userAccountRepository.updateProfileForCompletedOnboarding(
            principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.empty());
    when(adminAuthRepository.completeOnboarding(principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(record, NOW)));

    var result =
        createService()
            .completeOnboarding(principal, new UserResourceTarget.Me(), sampleMutation());

    var expected =
        new CompleteOnboardingResult.Completed(
            new CompleteOnboardingResponse(
                new ProfileResponse(
                    "users/" + principal.publicId().value() + "/profile",
                    "Rowan Vale",
                    "they/them",
                    null,
                    NOW),
                NOW));
    assertThat(result).isEqualTo(expected);
    verify(userAccountRepository)
        .updateProfileForCompletedOnboarding(principal.userId(), sampleCommand(), NOW);
    verify(adminAuthRepository).completeOnboarding(principal.userId(), sampleCommand(), NOW);
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    assertNoPiiLogged();
  }

  @Test
  void completeOnboarding_postOnboardingReplay_updatesViaPrimaryUserRlsAndPreservesCompleteTime() {
    var principal = samplePrincipal();
    var record =
        new UserProfileRecord(
            principal.userId(),
            principal.publicId(),
            "Rowan Vale",
            Optional.of("they/them"),
            Optional.empty(),
            NOW);
    when(userAccountRepository.updateProfileForCompletedOnboarding(
            principal.userId(), sampleCommand(), NOW))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(record, EARLIER)));

    var service = createService();
    var byMe = service.completeOnboarding(principal, new UserResourceTarget.Me(), sampleMutation());
    var byId =
        service.completeOnboarding(
            principal, new UserResourceTarget.ByPublicId(principal.publicId()), sampleMutation());

    var expected =
        new CompleteOnboardingResult.Completed(
            new CompleteOnboardingResponse(
                new ProfileResponse(
                    "users/" + principal.publicId().value() + "/profile",
                    "Rowan Vale",
                    "they/them",
                    null,
                    NOW),
                EARLIER));
    assertThat(byMe).isEqualTo(expected);
    assertThat(byId).isEqualTo(expected);
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    assertNoPiiLogged();
  }

  private ProfileService createService() {
    return DefaultProfileService.create(
        AdminAuthBulkhead.create(adminAuthRepository), userAccountRepository, FIXED_CLOCK);
  }

  private TaytAuthenticatedPrincipal samplePrincipal() {
    return new TaytAuthenticatedPrincipal(
        uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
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
                .doesNotContain("Parlor"));
  }
}
