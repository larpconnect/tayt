package org.larpconnect.tayt.server.studio;

import static java.util.Arrays.deepToString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.LANTERN_ALIAS;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.LANTERN_DISPLAY_NAME;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.adminRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.approvedRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.cancelledRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.pendingRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.rejectedRecord;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.ApproveStudioRequestResult;
import org.larpconnect.tayt.api.studio.CancelStudioRequestResult;
import org.larpconnect.tayt.api.studio.CreateStudioRequestCommand;
import org.larpconnect.tayt.api.studio.CreateStudioRequestResult;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResponse;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResult;
import org.larpconnect.tayt.api.studio.RejectStudioRequestCommand;
import org.larpconnect.tayt.api.studio.RejectStudioRequestResult;
import org.larpconnect.tayt.api.studio.StudioRequestPageRequest;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioRequestState;
import org.larpconnect.tayt.api.studio.StudioResponse;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.studio.ApproveStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.CancelStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.CreateStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.RejectStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.StudioCreationMode;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestAdminPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestOwnPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.studio.StudioRequestStatus;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
final class StudioRequestServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-30T03:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private AdminAuthBulkhead adminAuthBulkhead;
  @Mock private StudioRequestBulkhead studioRequestBulkhead;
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
  void createStudioRequest_created_projectsRequesterDtoForwardsSettingsAndLogsWithoutNotes() {
    stubPassthroughAdminBulkhead();
    var principal = samplePrincipal();
    var requestId = uuidGenerator.nextStudioRequestId();
    var record =
        pendingRecord(
            requestId, NOW, Optional.of("Chamber larps"), Optional.of("Private note to ops"));
    var service = createService(StudioRegistrationMode.ADMIN_APPROVAL, 3, 2);
    var command =
        new CreateStudioRequestCommand(
            LANTERN_DISPLAY_NAME,
            LANTERN_ALIAS,
            Optional.of("Chamber larps"),
            Optional.of("Private note to ops"));
    when(studioRequestRepository.createRequest(any()))
        .thenReturn(new CreateStudioRequestOutcome.Created(record));

    var result = service.createStudioRequest(principal, command);

    assertThat(result)
        .isEqualTo(
            new CreateStudioRequestResult.Created(StudioRequestProjections.toRequesterDto(record)));
    var dto = ((CreateStudioRequestResult.Created) result).studioRequest();
    assertThat(dto.requester()).isNull();
    assertThat(dto.privateRejectionReason()).isNull();
    assertThat(dto.decidedBy()).isNull();
    verify(studioRequestRepository)
        .createRequest(
            argThat(cmd ->
                cmd.actorUserId().equals(principal.userId())
                    && cmd.registrationMode() == StudioCreationMode.ADMIN_APPROVAL
                    && cmd.maxOwnedStudiosPerUser() == 3
                    && cmd.maxOpenRequestsPerUser() == 2
                    && cmd.now().equals(NOW)));
    assertSingleLog(
        Level.INFO,
        "event=studio.request.create.succeeded actor_public_id="
            + principal.publicId().value()
            + " request_id="
            + requestId.value()
            + " alias=lantern-guild",
        "Private note to ops",
        "Chamber larps",
        principal.userId().value().toString());
  }

  @Test
  void createStudioRequest_allRejectionOutcomes_mapExhaustivelyAndLogWarnings() {
    stubPassthroughAdminBulkhead();
    var principal = samplePrincipal();
    var service = createService(StudioRegistrationMode.ADMIN_APPROVAL, 3, 1);
    var command =
        new CreateStudioRequestCommand(
            LANTERN_DISPLAY_NAME, LANTERN_ALIAS, Optional.empty(), Optional.empty());
    when(studioRequestRepository.createRequest(any()))
        .thenReturn(new CreateStudioRequestOutcome.ActorNotFound())
        .thenReturn(new CreateStudioRequestOutcome.RegistrationModeForbidden())
        .thenReturn(new CreateStudioRequestOutcome.InstanceAdminDirectCreateRequired())
        .thenReturn(new CreateStudioRequestOutcome.OnboardingRequired())
        .thenReturn(new CreateStudioRequestOutcome.OpenRequestLimitReached(1, 1))
        .thenReturn(new CreateStudioRequestOutcome.OwnershipQuotaReached(2, 1, 3))
        .thenReturn(new CreateStudioRequestOutcome.AliasAlreadyExists());

    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(new CreateStudioRequestResult.Unauthorized("Authentication is required", true));
    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(
            new CreateStudioRequestResult.Forbidden(
                "Studio approval requests are not enabled in the current registration mode."));
    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(
            new CreateStudioRequestResult.Forbidden(
                "Instance admins can create Studios directly without submitting an approval"
                    + " request."));
    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(
            new CreateStudioRequestResult.Forbidden(
                "Complete User onboarding before requesting a Studio."));
    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(
            new CreateStudioRequestResult.Conflict("Open Studio request limit reached (1 of 1)."));
    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(
            new CreateStudioRequestResult.Conflict(
                "Studio ownership limit reached (2 owned + 1 pending of 3)."));
    assertThat(service.createStudioRequest(principal, command))
        .isEqualTo(
            new CreateStudioRequestResult.Conflict(
                "A Studio or pending Studio request with that alias already exists."));
    assertThat(logAppender.list).hasSize(7).allMatch(e -> e.getLevel() == Level.WARN);
  }

  @ParameterizedTest
  @EnumSource(
      value = StudioRegistrationMode.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = "ADMIN_APPROVAL")
  void createStudioRequest_nonAdminApprovalModes_shortCircuitBeforeBulkheadWithForbidden(
      StudioRegistrationMode mode) {
    var principal = samplePrincipal();
    var readBulkhead = StudioReadBulkhead.create(studioRepository, studioRequestRepository);
    var settings =
        new StudioRegistrationSettings(
            mode, 3, 1, StudioRegistrationSettings.DEFAULT_INVITE_TTL, 3, 1, 1, 1, 1);
    var service =
        DefaultStudioRequestService.create(
            studioRequestBulkhead, readBulkhead, settings, uuidGenerator, FIXED_CLOCK);
    var command =
        new CreateStudioRequestCommand(
            LANTERN_DISPLAY_NAME,
            LANTERN_ALIAS,
            Optional.of("Chamber larps"),
            Optional.of("Private note to ops"));

    var result = service.createStudioRequest(principal, command);

    assertThat(result)
        .isEqualTo(
            new CreateStudioRequestResult.Forbidden(
                "Studio approval requests are not enabled in the current registration mode."));
    verifyNoInteractions(studioRequestBulkhead, adminAuthBulkhead, studioRequestRepository);
    assertSingleLog(
        Level.WARN,
        "event=studio.request.create.forbidden actor_public_id="
            + principal.publicId().value()
            + " reason=registration_mode_forbidden",
        "Private note to ops",
        "Chamber larps",
        principal.userId().value().toString());
  }

  @Test
  void listStudioRequests_mineOnlyTrue_routesThroughStudioReadBulkheadWithoutAdminBulkhead() {
    var principal = samplePrincipal();
    var service = createService(StudioRegistrationMode.ADMIN_APPROVAL, 3, 1);
    var approved =
        approvedRecord(
            uuidGenerator.nextStudioRequestId(), uuidGenerator.nextPublicStudioId(), NOW);
    var rejected =
        rejectedRecord(uuidGenerator.nextStudioRequestId(), NOW, Optional.of("Use full name"));
    var cancelled = cancelledRecord(uuidGenerator.nextStudioRequestId(), NOW);
    when(studioRequestRepository.listOwnRequests(
            principal.userId(), Optional.of(StudioRequestStatus.APPROVED), 20, Optional.empty()))
        .thenReturn(
            new StudioRequestOwnPageResult.Page(ImmutableList.of(approved), Optional.of("cur-2")));
    when(studioRequestRepository.listOwnRequests(
            principal.userId(), Optional.of(StudioRequestStatus.REJECTED), 10, Optional.of("c2")))
        .thenReturn(
            new StudioRequestOwnPageResult.Page(ImmutableList.of(rejected), Optional.empty()));
    when(studioRequestRepository.listOwnRequests(
            principal.userId(), Optional.of(StudioRequestStatus.CANCELLED), 10, Optional.empty()))
        .thenReturn(
            new StudioRequestOwnPageResult.Page(ImmutableList.of(cancelled), Optional.empty()));
    when(studioRequestRepository.listOwnRequests(
            principal.userId(), Optional.of(StudioRequestStatus.PENDING), 20, Optional.of("bad")))
        .thenReturn(new StudioRequestOwnPageResult.InvalidPageToken());

    assertThat(
            service.listStudioRequests(
                principal, ownPage(StudioRequestState.APPROVED, 20, Optional.empty())))
        .isEqualTo(
            new ListStudioRequestsResult.Success(
                new ListStudioRequestsResponse(
                    ImmutableList.of(StudioRequestProjections.toRequesterDto(approved)), "cur-2")));
    assertThat(
            service.listStudioRequests(
                principal, ownPage(StudioRequestState.REJECTED, 10, Optional.of("c2"))))
        .isInstanceOf(ListStudioRequestsResult.Success.class);
    assertThat(
            service.listStudioRequests(
                principal, ownPage(StudioRequestState.CANCELLED, 10, Optional.empty())))
        .isInstanceOf(ListStudioRequestsResult.Success.class);
    assertThat(
            service.listStudioRequests(
                principal, ownPage(StudioRequestState.PENDING, 20, Optional.of("bad"))))
        .isEqualTo(new ListStudioRequestsResult.BadRequest("Invalid pageToken"));
    verifyNoInteractions(adminAuthBulkhead);
    verify(studioRequestRepository, never()).listAdminRequests(any(), any(), any(int.class), any());
  }

  private static StudioRequestPageRequest ownPage(
      StudioRequestState state, int pageSize, Optional<String> pageToken) {
    return new StudioRequestPageRequest(true, Optional.of(state), pageSize, pageToken);
  }

  @Test
  void listStudioRequests_adminQueue_routesThroughRequestBulkheadAndMapsAdminFieldsAndErrors() {
    stubPassthroughAdminBulkhead();
    var admin = samplePrincipal();
    var rejectedCore =
        rejectedRecord(uuidGenerator.nextStudioRequestId(), NOW, Optional.of("Shared feedback"));
    var enriched =
        adminRecord(
            rejectedCore,
            uuidGenerator.nextPublicUserId(),
            admin.publicId(),
            Optional.of("Internal ticket #42"));
    var service = createService(StudioRegistrationMode.ADMIN_APPROVAL, 3, 1);
    when(studioRequestRepository.listAdminRequests(
            admin.userId(), Optional.empty(), 20, Optional.empty()))
        .thenReturn(
            new StudioRequestAdminPageResult.Page(
                ImmutableList.of(enriched), Optional.of("next-admin")))
        .thenReturn(new StudioRequestAdminPageResult.NotInstanceAdmin());
    when(studioRequestRepository.listAdminRequests(
            admin.userId(), Optional.empty(), 20, Optional.of("bad")))
        .thenReturn(new StudioRequestAdminPageResult.InvalidPageToken());

    var page =
        service.listStudioRequests(
            admin, new StudioRequestPageRequest(false, Optional.empty(), 20, Optional.empty()));
    assertThat(page)
        .isEqualTo(
            new ListStudioRequestsResult.Success(
                new ListStudioRequestsResponse(
                    ImmutableList.of(StudioRequestProjections.toAdminDto(enriched)),
                    "next-admin")));
    assertThat(
            service.listStudioRequests(
                admin, new StudioRequestPageRequest(false, Optional.empty(), 20, Optional.empty())))
        .isEqualTo(
            new ListStudioRequestsResult.Forbidden(
                "Only Instance Admins may list all Studio requests."));
    assertThat(
            service.listStudioRequests(
                admin,
                new StudioRequestPageRequest(false, Optional.empty(), 20, Optional.of("bad"))))
        .isEqualTo(new ListStudioRequestsResult.BadRequest("Invalid pageToken"));
    assertNoSecretsLogged("Internal ticket #42", "rowan@example.org", "ops@example.org");
  }

  @Test
  void cancelStudioRequest_allOutcomes_mapExhaustivelyAndEmitAuditLogs() {
    stubPassthroughAdminBulkhead();
    var principal = samplePrincipal();
    var requestId = uuidGenerator.nextStudioRequestId();
    var cancelled = cancelledRecord(requestId, NOW);
    var service = createService(StudioRegistrationMode.ADMIN_ONLY, 3, 1);
    when(studioRequestRepository.cancelRequest(principal.userId(), requestId, NOW))
        .thenReturn(new CancelStudioRequestOutcome.Cancelled(cancelled))
        .thenReturn(new CancelStudioRequestOutcome.NotFound())
        .thenReturn(new CancelStudioRequestOutcome.NotRequestOwner())
        .thenReturn(new CancelStudioRequestOutcome.AlreadyTerminal());

    assertThat(service.cancelStudioRequest(principal, requestId))
        .isEqualTo(
            new CancelStudioRequestResult.Cancelled(
                StudioRequestProjections.toRequesterDto(cancelled)));
    assertThat(service.cancelStudioRequest(principal, requestId))
        .isEqualTo(new CancelStudioRequestResult.NotFound("Studio request was not found."));
    assertThat(service.cancelStudioRequest(principal, requestId))
        .isEqualTo(
            new CancelStudioRequestResult.Forbidden(
                "Only the requesting User may cancel this Studio request."));
    assertThat(service.cancelStudioRequest(principal, requestId))
        .isEqualTo(
            new CancelStudioRequestResult.Conflict(
                "Studio request is no longer pending and cannot be cancelled."));
    assertThat(logAppender.list).hasSize(4);
    assertThat(logAppender.list.get(0).getLevel()).isEqualTo(Level.INFO);
  }

  @Test
  void approveStudioRequest_allOutcomes_mintsStudioIdsAndEmitsNonPiiAuditLogs() {
    stubPassthroughAdminBulkhead();
    var admin = samplePrincipal();
    var requestId = uuidGenerator.nextStudioRequestId();
    var studioPublicId = uuidGenerator.nextPublicStudioId();
    var approvedAdmin =
        adminRecord(
            approvedRecord(requestId, studioPublicId, NOW),
            uuidGenerator.nextPublicUserId(),
            admin.publicId(),
            Optional.empty());
    var service = createService(StudioRegistrationMode.ADMIN_APPROVAL, 3, 1);
    when(studioRequestRepository.approveRequest(any()))
        .thenReturn(new ApproveStudioRequestOutcome.Approved(approvedAdmin))
        .thenReturn(new ApproveStudioRequestOutcome.NotInstanceAdmin())
        .thenReturn(new ApproveStudioRequestOutcome.NotFound())
        .thenReturn(new ApproveStudioRequestOutcome.AlreadyTerminal());

    var approved = service.approveStudioRequest(admin, requestId);
    assertThat(approved)
        .isEqualTo(
            new ApproveStudioRequestResult.Approved(
                StudioRequestProjections.toAdminDto(approvedAdmin)));
    assertThat(((ApproveStudioRequestResult.Approved) approved).studioRequest().approvedStudio())
        .isEqualTo(StudioResponse.canonicalName(studioPublicId));
    assertThat(service.approveStudioRequest(admin, requestId))
        .isEqualTo(
            new ApproveStudioRequestResult.Forbidden(
                "Only Instance Admins may approve Studio requests."));
    assertThat(service.approveStudioRequest(admin, requestId))
        .isEqualTo(new ApproveStudioRequestResult.NotFound("Studio request was not found."));
    assertThat(service.approveStudioRequest(admin, requestId))
        .isEqualTo(
            new ApproveStudioRequestResult.Conflict(
                "Studio request has already been decided or cancelled."));
    assertNoSecretsLogged(
        "rowan@example.org", "ops@example.org", admin.userId().value().toString());
  }

  @Test
  void rejectStudioRequest_dualReasonsAndErrors_neverLogsPrivateOrSharedReasonText() {
    stubPassthroughAdminBulkhead();
    var admin = samplePrincipal();
    var requestId = uuidGenerator.nextStudioRequestId();
    var rejectedWithBoth =
        adminRecord(
            rejectedRecord(requestId, NOW, Optional.of("Shared reason text")),
            uuidGenerator.nextPublicUserId(),
            admin.publicId(),
            Optional.of("Top secret moderator note #99"));
    var service = createService(StudioRegistrationMode.ADMIN_APPROVAL, 3, 1);
    var expectedDbCmd =
        StudioRequestFlowSupport.toDatabaseRejectCommand(
            admin.userId(),
            requestId,
            Optional.of("Shared reason text"),
            Optional.of("Top secret moderator note #99"),
            NOW);
    when(studioRequestRepository.rejectRequest(eq(expectedDbCmd)))
        .thenReturn(new RejectStudioRequestOutcome.Rejected(rejectedWithBoth))
        .thenReturn(new RejectStudioRequestOutcome.NotInstanceAdmin())
        .thenReturn(new RejectStudioRequestOutcome.NotFound())
        .thenReturn(new RejectStudioRequestOutcome.AlreadyTerminal());

    var command =
        new RejectStudioRequestCommand(
            Optional.of("Shared reason text"), Optional.of("Top secret moderator note #99"));
    assertThat(service.rejectStudioRequest(admin, requestId, command))
        .isEqualTo(
            new RejectStudioRequestResult.Rejected(
                StudioRequestProjections.toAdminDto(rejectedWithBoth)));
    assertThat(service.rejectStudioRequest(admin, requestId, command))
        .isEqualTo(
            new RejectStudioRequestResult.Forbidden(
                "Only Instance Admins may reject Studio requests."));
    assertThat(service.rejectStudioRequest(admin, requestId, command))
        .isEqualTo(new RejectStudioRequestResult.NotFound("Studio request was not found."));
    assertThat(service.rejectStudioRequest(admin, requestId, command))
        .isEqualTo(
            new RejectStudioRequestResult.Conflict(
                "Studio request has already been decided or cancelled."));
    assertThat(logAppender.list.get(0).getFormattedMessage())
        .contains("has_shared_reason=true", "has_private_reason=true");
    assertNoSecretsLogged(
        "Top secret moderator note #99",
        "Shared reason text",
        "rowan@example.org",
        "ops@example.org",
        admin.userId().value().toString());
  }

  private void stubPassthroughAdminBulkhead() {
    when(adminAuthBulkhead.execute(any()))
        .thenAnswer(invocation -> {
          Supplier<?> supplier = invocation.getArgument(0);
          return supplier.get();
        });
  }

  private StudioRequestService createService(
      StudioRegistrationMode mode, int maxOwned, int maxOpen) {
    var requestBulkhead = StudioRequestBulkhead.create(adminAuthBulkhead, studioRequestRepository);
    var readBulkhead = StudioReadBulkhead.create(studioRepository, studioRequestRepository);
    var settings =
        new StudioRegistrationSettings(
            mode, maxOwned, maxOpen, StudioRegistrationSettings.DEFAULT_INVITE_TTL, 3, 1, 1, 1, 1);
    return DefaultStudioRequestService.create(
        requestBulkhead, readBulkhead, settings, uuidGenerator, FIXED_CLOCK);
  }

  private TaytAuthenticatedPrincipal samplePrincipal() {
    return new TaytAuthenticatedPrincipal(
        uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
  }

  private void assertSingleLog(Level level, String expectedMessage, String... forbidden) {
    assertThat(logAppender.list).hasSize(1);
    var event = logAppender.list.get(0);
    assertThat(event.getLevel()).isEqualTo(level);
    assertThat(event.getFormattedMessage()).isEqualTo(expectedMessage);
    assertNoSecretsLogged(forbidden);
  }

  private void assertNoSecretsLogged(String... forbidden) {
    assertThat(logAppender.list)
        .allSatisfy(event -> {
          var msg = event.getFormattedMessage();
          var kv = String.valueOf(event.getKeyValuePairs());
          var args = deepToString(event.getArgumentArray());
          for (var secret : forbidden) {
            assertThat(msg).doesNotContain(secret);
            assertThat(kv).doesNotContain(secret);
            assertThat(args).doesNotContain(secret);
          }
        });
  }

  private static Logger serviceLogger() {
    return (Logger) LoggerFactory.getLogger(DefaultStudioRequestService.class);
  }
}
