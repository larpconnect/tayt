package org.larpconnect.tayt.server.studio;

import static java.util.Arrays.deepToString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.CreateStudioCommand;
import org.larpconnect.tayt.api.studio.CreateStudioResult;
import org.larpconnect.tayt.api.studio.GetStudioResult;
import org.larpconnect.tayt.api.studio.ListStudiosResponse;
import org.larpconnect.tayt.api.studio.ListStudiosResult;
import org.larpconnect.tayt.api.studio.StudioPageRequest;
import org.larpconnect.tayt.api.studio.StudioResourceTarget;
import org.larpconnect.tayt.api.studio.StudioResponse;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioCreationMode;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
final class StudioServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-29T02:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private AdminAuthRepository adminAuthRepository;
  @Mock private StudioRepository studioRepository;
  @Mock private StudioRequestRepository studioRequestRepository;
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
  void createStudio_selfServeCreated_mapsResponseForwardsPolicyAndLogsNonPiiAuditFields() {
    var principal = samplePrincipal();
    var studioRecord = sampleStudioRecord(true, Optional.of("Parlor larps"));
    var service = createService(studioSettings(StudioRegistrationMode.SELF_SERVE, 4));
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.of("Parlor larps"),
            Optional.empty(),
            Optional.empty());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.Created(studioRecord, Optional.empty()));

    var created = service.createStudio(principal, command);
    assertThat(created)
        .isEqualTo(
            new CreateStudioResult.Created(
                new StudioResponse(
                    StudioResponse.canonicalName(studioRecord.publicId()),
                    studioRecord.alias(),
                    studioRecord.displayName(),
                    "Parlor larps",
                    true,
                    NOW,
                    NOW)));
    verify(studioRepository)
        .createStudio(
            argThat(cmd ->
                cmd.actorUserId().equals(principal.userId())
                    && cmd.inviteTokenHashBase64Url().isEmpty()
                    && cmd.registrationMode() == StudioCreationMode.SELF_SERVE
                    && cmd.maxOwnedStudiosPerUser() == 4
                    && cmd.now().equals(NOW)));
    assertThat(logAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .contains(
                  "event=studio.create.succeeded",
                  "actor_public_id=" + principal.publicId().value(),
                  "studio_public_id=" + studioRecord.publicId().value(),
                  "delegated=false",
                  "mode=SELF_SERVE")
              .doesNotContain("redeemed_invite_id=");
          assertEventContainsNoSecrets(
              event, principal.userId().value().toString(), studioRecord.id().value().toString());
        });
  }

  @Test
  void createStudio_delegatedAdminOnly_logsDelegatedTrueWithoutOwnerEmailOrInternalIds() {
    var principal = samplePrincipal();
    var studioRecord = sampleStudioRecord(false, Optional.empty());
    var service = createService(StudioRegistrationSettings.defaults());
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.empty(),
            Optional.of("director@example.org"),
            Optional.empty());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.Created(studioRecord, Optional.empty()));

    assertThat(service.createStudio(principal, command))
        .isInstanceOf(CreateStudioResult.Created.class);
    assertThat(logAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .contains("event=studio.create.succeeded")
              .contains("actor_public_id=" + principal.publicId().value())
              .contains("studio_public_id=" + studioRecord.publicId().value())
              .contains("delegated=true")
              .contains("mode=ADMIN_ONLY")
              .doesNotContain("director@example.org")
              .doesNotContain(principal.userId().value().toString())
              .doesNotContain(studioRecord.id().value().toString());
        });
  }

  @Test
  void createStudio_withInviteToken_hashesTokenLogsInviteIdOnlyAndNeverLeaksSecret() {
    var principal = samplePrincipal();
    var studioRecord = sampleStudioRecord(true, Optional.empty());
    var inviteId = uuidGenerator.nextStudioInviteId();
    var rawToken = OpaqueTokenGenerator.system().nextToken();
    var expectedHash = TokenDigests.sha256Base64Url(rawToken);
    var settings = studioSettings(StudioRegistrationMode.INVITE_ONLY, 3);
    var service = createService(settings);
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.empty(),
            Optional.empty(),
            Optional.of(rawToken));
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.Created(studioRecord, Optional.of(inviteId)));

    assertThat(service.createStudio(principal, command))
        .isInstanceOf(CreateStudioResult.Created.class);
    verify(studioRepository)
        .createStudio(
            argThat(cmd ->
                cmd.inviteTokenHashBase64Url().equals(Optional.of(expectedHash))
                    && cmd.registrationMode() == StudioCreationMode.INVITE_ONLY));
    assertThat(logAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .contains("event=studio.create.succeeded")
              .contains("actor_public_id=" + principal.publicId().value())
              .contains("studio_public_id=" + studioRecord.publicId().value())
              .contains("mode=INVITE_ONLY")
              .contains("redeemed_invite_id=" + inviteId.value());
          assertEventContainsNoSecrets(
              event,
              rawToken,
              expectedHash,
              principal.userId().value().toString(),
              studioRecord.id().value().toString());
        });
  }

  @Test
  void createStudio_coreRejectionOutcomes_mapExhaustively() {
    var principal = samplePrincipal();
    var adminOnlyService = createService(StudioRegistrationSettings.defaults());
    var inviteOnlyService = createService(studioSettings(StudioRegistrationMode.INVITE_ONLY, 3));
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.ActorNotFound())
        .thenReturn(new CreateStudioOutcome.OwnerEmailForbidden())
        .thenReturn(new CreateStudioOutcome.OnboardingRequired())
        .thenReturn(new CreateStudioOutcome.RegistrationRestricted())
        .thenReturn(new CreateStudioOutcome.RegistrationRestricted())
        .thenReturn(new CreateStudioOutcome.OwnerEmailNotFound())
        .thenReturn(new CreateStudioOutcome.QuotaExceeded(4, 4))
        .thenReturn(new CreateStudioOutcome.AliasAlreadyExists());

    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Unauthorized("Authentication is required", true));
    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Forbidden(
                "Only Instance Admins may assign an initial ownerEmail"));
    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Forbidden("Complete User onboarding before creating a Studio"));
    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Forbidden("Studio creation is restricted to Instance Admins"));
    assertThat(inviteOnlyService.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Forbidden("Studio creation currently requires an invitation."));
    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.NotFound(
                "No verified User account matches the requested ownerEmail"));
    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Conflict("Studio ownership limit reached (4 of 4)"));
    assertThat(adminOnlyService.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Conflict("A Studio with that alias already exists"));
  }

  @Test
  void createStudio_approvalRequiredOutcome_mapsTo403AndLogsReason() {
    var principal = samplePrincipal();
    var approvalService = createService(studioSettings(StudioRegistrationMode.ADMIN_APPROVAL, 3));
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.ApprovalRequired());

    assertThat(approvalService.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Forbidden(
                "Direct Studio creation is disabled; submit a Studio approval request instead."));
    assertThat(logAppender.list)
        .anySatisfy(event ->
            assertThat(event.getFormattedMessage())
                .isEqualTo("event=studio.create.forbidden reason=approval_required"));
  }

  @Test
  void createStudio_inviteRejectionOutcomes_mapExhaustivelyAndNeverLeakSecrets() {
    var principal = samplePrincipal();
    final var rawToken = OpaqueTokenGenerator.system().nextToken();
    final var tokenHash = TokenDigests.sha256Base64Url(rawToken);
    var service = createService(studioSettings(StudioRegistrationMode.INVITE_ONLY, 3));
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.empty(),
            Optional.empty(),
            Optional.of(rawToken));
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.InviteNotFound())
        .thenReturn(new CreateStudioOutcome.InviteAlreadyRedeemed())
        .thenReturn(new CreateStudioOutcome.InviteRevoked())
        .thenReturn(new CreateStudioOutcome.InviteExpired())
        .thenReturn(new CreateStudioOutcome.InviteEmailMismatch());

    assertThat(service.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.NotFound("Studio invite was not found."));
    assertThat(service.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Conflict("This Studio invite has already been redeemed."));
    assertThat(service.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Conflict("This Studio invite has been revoked."));
    assertThat(service.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Conflict("This Studio invite has expired."));
    assertThat(service.createStudio(principal, command))
        .isEqualTo(
            new CreateStudioResult.Forbidden(
                "This Studio invite is restricted to a different verified email address."));
    assertThat(logAppender.list).hasSize(5);
    var expectedReasons =
        ImmutableList.of(
            "reason=invite_not_found",
            "reason=invite_already_redeemed",
            "reason=invite_revoked",
            "reason=invite_expired",
            "reason=invite_email_mismatch");
    for (int i = 0; i < expectedReasons.size(); i++) {
      var event = logAppender.list.get(i);
      assertThat(event.getLevel()).isEqualTo(Level.WARN);
      assertThat(event.getFormattedMessage())
          .contains(expectedReasons.get(i))
          .contains("actor_public_id=" + principal.publicId().value());
      assertEventContainsNoSecrets(
          event, rawToken, tokenHash, principal.userId().value().toString());
    }
  }

  private static StudioRegistrationSettings studioSettings(
      StudioRegistrationMode mode, int maxOwnedStudiosPerUser) {
    return new StudioRegistrationSettings(
        mode,
        maxOwnedStudiosPerUser,
        1,
        StudioRegistrationSettings.DEFAULT_INVITE_TTL,
        3,
        1,
        1,
        1,
        1);
  }

  private static void assertEventContainsNoSecrets(ILoggingEvent event, String... secrets) {
    var message = event.getFormattedMessage();
    var keyValues = String.valueOf(event.getKeyValuePairs());
    var args = deepToString(event.getArgumentArray());
    for (var secret : secrets) {
      assertThat(message).doesNotContain(secret);
      assertThat(keyValues).doesNotContain(secret);
      assertThat(args).doesNotContain(secret);
    }
  }

  @Test
  void listStudios_pagesAndInvalidToken_delegateToUserRlsAndMapResponses() {
    var principal = samplePrincipal();
    var studio = sampleStudioRecord(false, Optional.empty());
    var service = createService(StudioRegistrationSettings.defaults());
    when(studioRepository.listStudios(principal.userId(), true, 20, null))
        .thenReturn(new StudioPageResult.Page(ImmutableList.of(studio), Optional.of("tok-2")));
    when(studioRepository.listStudios(principal.userId(), false, 10, "tok-2"))
        .thenReturn(new StudioPageResult.Page(ImmutableList.of(), Optional.empty()));
    when(studioRepository.listStudios(principal.userId(), false, 10, "bad"))
        .thenReturn(new StudioPageResult.InvalidPageToken());

    var page1 = service.listStudios(principal, new StudioPageRequest(true, 20, Optional.empty()));
    assertThat(page1)
        .isEqualTo(
            new ListStudiosResult.Success(
                new ListStudiosResponse(
                    ImmutableList.of(StudioFlowSupport.toStudioResponse(studio)), "tok-2")));

    var page2 =
        service.listStudios(principal, new StudioPageRequest(false, 10, Optional.of("tok-2")));
    assertThat(page2)
        .isEqualTo(new ListStudiosResult.Success(new ListStudiosResponse(ImmutableList.of(), "")));

    var invalid =
        service.listStudios(principal, new StudioPageRequest(false, 10, Optional.of("bad")));
    assertThat(invalid).isEqualTo(new ListStudiosResult.BadRequest("Invalid pageToken"));
  }

  @Test
  void fetchStudio_byPublicIdAndByAlias_routesToMatchingRepositoryLookup() {
    var principal = samplePrincipal();
    var studio = sampleStudioRecord(true, Optional.empty());
    var missingPublicId = uuidGenerator.nextPublicStudioId();
    var missingAlias = StudioAlias.parse("missing-studio");
    var service = createService(StudioRegistrationSettings.defaults());

    when(studioRepository.findStudioByPublicId(principal.userId(), studio.publicId()))
        .thenReturn(Optional.of(studio));
    when(studioRepository.findStudioByAlias(principal.userId(), studio.alias()))
        .thenReturn(Optional.of(studio));
    when(studioRepository.findStudioByPublicId(principal.userId(), missingPublicId))
        .thenReturn(Optional.empty());
    when(studioRepository.findStudioByAlias(principal.userId(), missingAlias))
        .thenReturn(Optional.empty());

    var expectedFound = new GetStudioResult.Found(StudioFlowSupport.toStudioResponse(studio));
    assertThat(
            service.fetchStudio(principal, new StudioResourceTarget.ByPublicId(studio.publicId())))
        .isEqualTo(expectedFound);
    assertThat(service.fetchStudio(principal, new StudioResourceTarget.ByAlias(studio.alias())))
        .isEqualTo(expectedFound);
    assertThat(service.fetchStudio(principal, new StudioResourceTarget.ByPublicId(missingPublicId)))
        .isEqualTo(new GetStudioResult.NotFound("Studio not found"));
    assertThat(service.fetchStudio(principal, new StudioResourceTarget.ByAlias(missingAlias)))
        .isEqualTo(new GetStudioResult.NotFound("Studio not found"));
  }

  private StudioService createService(StudioRegistrationSettings settings) {
    var createBulkhead =
        StudioCreateBulkhead.create(
            AdminAuthBulkhead.create(adminAuthRepository), studioRepository);
    var readBulkhead = StudioReadBulkhead.create(studioRepository, studioRequestRepository);
    return DefaultStudioService.create(
        createBulkhead, readBulkhead, settings, uuidGenerator, FIXED_CLOCK);
  }

  private static Logger serviceLogger() {
    return (Logger) LoggerFactory.getLogger(DefaultStudioService.class);
  }

  private TaytAuthenticatedPrincipal samplePrincipal() {
    return new TaytAuthenticatedPrincipal(
        uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
  }

  private StudioRecord sampleStudioRecord(boolean viewerIsAdmin, Optional<String> description) {
    return new StudioRecord(
        uuidGenerator.nextStudioId(),
        uuidGenerator.nextPublicStudioId(),
        StudioAlias.parse("emerald-troupe"),
        "Emerald Troupe",
        description,
        viewerIsAdmin,
        NOW,
        NOW);
  }
}
