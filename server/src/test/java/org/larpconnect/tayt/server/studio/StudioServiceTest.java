package org.larpconnect.tayt.server.studio;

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
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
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
    var settings = new StudioRegistrationSettings(StudioRegistrationMode.SELF_SERVE, 4, 3, 2);
    var service = createService(settings);
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.of("Parlor larps"),
            Optional.empty());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.Created(studioRecord));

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
                    && cmd.allowSelfServe()
                    && cmd.maxOwnedStudiosPerUser() == 4
                    && cmd.now().equals(NOW)));
    assertThat(logAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .contains("event=studio.create.succeeded")
              .contains("actor_public_id=" + principal.publicId().value())
              .contains("studio_public_id=" + studioRecord.publicId().value())
              .contains("delegated=false")
              .contains("mode=SELF_SERVE")
              .doesNotContain(principal.userId().value().toString())
              .doesNotContain(studioRecord.id().value().toString());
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
            Optional.of("director@example.org"));
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.Created(studioRecord));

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
  void createStudio_allRejectionOutcomes_mapExhaustively() {
    var principal = samplePrincipal();
    var service = createService(StudioRegistrationSettings.defaults());
    var command =
        new CreateStudioCommand(
            "Emerald Troupe",
            StudioAlias.parse("emerald-troupe"),
            Optional.empty(),
            Optional.empty());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.ActorNotFound())
        .thenReturn(new CreateStudioOutcome.OwnerEmailForbidden())
        .thenReturn(new CreateStudioOutcome.OnboardingRequired())
        .thenReturn(new CreateStudioOutcome.RegistrationRestricted())
        .thenReturn(new CreateStudioOutcome.OwnerEmailNotFound())
        .thenReturn(new CreateStudioOutcome.QuotaExceeded(4, 4))
        .thenReturn(new CreateStudioOutcome.AliasAlreadyExists());

    assertThat(service.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Unauthorized("Authentication is required", true));
    assertThat(service.createStudio(principal, command))
        .isInstanceOf(CreateStudioResult.Forbidden.class);
    assertThat(service.createStudio(principal, command))
        .isInstanceOf(CreateStudioResult.Forbidden.class);
    assertThat(service.createStudio(principal, command))
        .isInstanceOf(CreateStudioResult.Forbidden.class);
    assertThat(service.createStudio(principal, command))
        .isInstanceOf(CreateStudioResult.NotFound.class);
    assertThat(service.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Conflict("Studio ownership limit reached (4 of 4)"));
    assertThat(service.createStudio(principal, command))
        .isEqualTo(new CreateStudioResult.Conflict("A Studio with that alias already exists"));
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
    var readBulkhead = StudioReadBulkhead.create(studioRepository);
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
