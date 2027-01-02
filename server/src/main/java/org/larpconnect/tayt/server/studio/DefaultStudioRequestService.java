package org.larpconnect.tayt.server.studio;

import com.google.errorprone.annotations.ImmutableTypeParameter;
import java.time.Clock;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.ApproveStudioRequestResult;
import org.larpconnect.tayt.api.studio.CancelStudioRequestResult;
import org.larpconnect.tayt.api.studio.CreateStudioRequestCommand;
import org.larpconnect.tayt.api.studio.CreateStudioRequestResult;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResult;
import org.larpconnect.tayt.api.studio.RejectStudioRequestCommand;
import org.larpconnect.tayt.api.studio.RejectStudioRequestResult;
import org.larpconnect.tayt.api.studio.StudioRequestPageRequest;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.larpconnect.tayt.server.studio.StudioRequestFlowSupport.MappedRequestOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link StudioRequestService} orchestrating {@code @Primary} {@code tayt_user} RLS
 * own-request listing behind {@link StudioReadBulkhead} and {@code @AdminDatabase} Studio request
 * submission, Instance Admin queue listing, requester {@code :cancel}, and Instance Admin {@code
 * :approve} / {@code :reject} moderation behind {@link StudioRequestBulkhead}.
 */
public final class DefaultStudioRequestService implements StudioRequestService {
  private final Logger logger = LoggerFactory.getLogger(DefaultStudioRequestService.class);
  private final StudioRequestBulkhead studioRequestBulkhead;
  private final StudioReadBulkhead studioReadBulkhead;
  private final StudioRegistrationSettings studioRegistrationSettings;
  private final UuidGenerator uuidGenerator;
  private final Clock clock;

  private DefaultStudioRequestService(
      StudioRequestBulkhead studioRequestBulkhead,
      StudioReadBulkhead studioReadBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      UuidGenerator uuidGenerator,
      Clock clock) {
    this.studioRequestBulkhead = studioRequestBulkhead;
    this.studioReadBulkhead = studioReadBulkhead;
    this.studioRegistrationSettings = studioRegistrationSettings;
    this.uuidGenerator = uuidGenerator;
    this.clock = clock;
  }

  /**
   * Creates a new {@link DefaultStudioRequestService} wired with {@code @AdminDatabase} request and
   * {@code tayt_user} read bulkheads, policy settings, UUIDv7/UUIDv4 generator, and UTC clock.
   */
  public static StudioRequestService create(
      StudioRequestBulkhead studioRequestBulkhead,
      StudioReadBulkhead studioReadBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      UuidGenerator uuidGenerator,
      Clock clock) {
    return new DefaultStudioRequestService(
        studioRequestBulkhead,
        studioReadBulkhead,
        studioRegistrationSettings,
        uuidGenerator,
        clock);
  }

  @Override
  public CreateStudioRequestResult createStudioRequest(
      TaytAuthenticatedPrincipal principal, CreateStudioRequestCommand command) {
    var mapped =
        StudioRequestFlowSupport.routeCreateMode(
            studioRegistrationSettings.mode(),
            principal.publicId(),
            () -> submitStudioRequest(principal, command));
    return recordOutcome(mapped);
  }

  @Override
  public ListStudioRequestsResult listStudioRequests(
      TaytAuthenticatedPrincipal principal, StudioRequestPageRequest pageRequest) {
    var mapped =
        StudioRequestFlowSupport.routeListScope(
            pageRequest.mineOnly(),
            () -> listOwnRequests(principal, pageRequest),
            () -> listAdminRequests(principal, pageRequest));
    return recordOutcome(mapped);
  }

  @Override
  public CancelStudioRequestResult cancelStudioRequest(
      TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId) {
    var outcome =
        studioRequestBulkhead.cancelRequest(principal.userId(), studioRequestId, clock.instant());
    return recordOutcome(
        StudioRequestFlowSupport.mapCancelOutcome(outcome, principal.publicId(), studioRequestId));
  }

  @Override
  public ApproveStudioRequestResult approveStudioRequest(
      TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId) {
    var dbCommand =
        StudioRequestFlowSupport.toDatabaseApproveCommand(
            principal.userId(),
            studioRequestId,
            uuidGenerator.nextStudioId(),
            uuidGenerator.nextPublicStudioId(),
            clock.instant());
    var outcome = studioRequestBulkhead.approveRequest(dbCommand);
    return recordOutcome(
        StudioRequestFlowSupport.mapApproveOutcome(outcome, principal.publicId(), studioRequestId));
  }

  @Override
  public RejectStudioRequestResult rejectStudioRequest(
      TaytAuthenticatedPrincipal principal,
      StudioRequestId studioRequestId,
      RejectStudioRequestCommand command) {
    var dbCommand =
        StudioRequestFlowSupport.toDatabaseRejectCommand(
            principal.userId(),
            studioRequestId,
            command.sharedReason(),
            command.privateReason(),
            clock.instant());
    var outcome = studioRequestBulkhead.rejectRequest(dbCommand);
    return recordOutcome(
        StudioRequestFlowSupport.mapRejectOutcome(outcome, principal.publicId(), studioRequestId));
  }

  private MappedRequestOutcome<CreateStudioRequestResult> submitStudioRequest(
      TaytAuthenticatedPrincipal principal, CreateStudioRequestCommand command) {
    var dbCommand =
        StudioRequestFlowSupport.toDatabaseCreateCommand(
            principal.userId(),
            uuidGenerator.nextStudioRequestId(),
            command.displayName(),
            command.alias(),
            command.description(),
            command.requestNote(),
            studioRegistrationSettings,
            clock.instant());
    var outcome = studioRequestBulkhead.createRequest(dbCommand);
    return StudioRequestFlowSupport.mapCreateOutcome(outcome, principal.publicId());
  }

  private MappedRequestOutcome<ListStudioRequestsResult> listOwnRequests(
      TaytAuthenticatedPrincipal principal, StudioRequestPageRequest pageRequest) {
    var statusFilter = StudioRequestProjections.toDatabaseStatusFilter(pageRequest.state());
    var pageResult =
        studioReadBulkhead.listOwnStudioRequests(
            principal.userId(), statusFilter, pageRequest.pageSize(), pageRequest.pageToken());
    return StudioRequestFlowSupport.mapOwnListOutcome(pageResult);
  }

  private MappedRequestOutcome<ListStudioRequestsResult> listAdminRequests(
      TaytAuthenticatedPrincipal principal, StudioRequestPageRequest pageRequest) {
    var statusFilter = StudioRequestProjections.toDatabaseStatusFilter(pageRequest.state());
    var pageResult =
        studioRequestBulkhead.listAdminRequests(
            principal.userId(), statusFilter, pageRequest.pageSize(), pageRequest.pageToken());
    return StudioRequestFlowSupport.mapAdminListOutcome(pageResult, principal.publicId());
  }

  private <@ImmutableTypeParameter R> R recordOutcome(MappedRequestOutcome<R> mapped) {
    return StudioRequestFlowSupport.recordAuditLog(
        mapped, message -> logger.info("{}", message), message -> logger.warn("{}", message));
  }
}
