package org.larpconnect.tayt.server.studio;

import java.time.Clock;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.CreateStudioCommand;
import org.larpconnect.tayt.api.studio.CreateStudioResult;
import org.larpconnect.tayt.api.studio.GetStudioResult;
import org.larpconnect.tayt.api.studio.ListStudiosResult;
import org.larpconnect.tayt.api.studio.StudioPageRequest;
import org.larpconnect.tayt.api.studio.StudioResourceTarget;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.larpconnect.tayt.server.studio.StudioFlowSupport.MappedCreateOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link StudioService} orchestrating bulkhead-protected {@code @AdminDatabase} Studio
 * creation under {@link StudioRegistrationSettings} and shared-bulkhead {@code @Primary} {@code
 * tayt_user} RLS Studio directory listing and lookup.
 */
public final class DefaultStudioService implements StudioService {
  private final Logger logger = LoggerFactory.getLogger(DefaultStudioService.class);
  private final StudioCreateBulkhead studioCreateBulkhead;
  private final StudioReadBulkhead studioReadBulkhead;
  private final StudioRegistrationSettings studioRegistrationSettings;
  private final UuidGenerator uuidGenerator;
  private final Clock clock;

  private DefaultStudioService(
      StudioCreateBulkhead studioCreateBulkhead,
      StudioReadBulkhead studioReadBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      UuidGenerator uuidGenerator,
      Clock clock) {
    this.studioCreateBulkhead = studioCreateBulkhead;
    this.studioReadBulkhead = studioReadBulkhead;
    this.studioRegistrationSettings = studioRegistrationSettings;
    this.uuidGenerator = uuidGenerator;
    this.clock = clock;
  }

  /**
   * Creates a new {@link DefaultStudioService} wired with class-level create/read bulkheads, policy
   * settings, identifier generator, and UTC clock.
   *
   * @param studioCreateBulkhead bulkhead capping Studio creation below {@code adminAuthBulkhead}
   * @param studioReadBulkhead shared bulkhead bounding {@code tayt_user} Studio directory reads
   * @param studioRegistrationSettings validated Studio registration settings
   * @param uuidGenerator RFC 9562 UUIDv7/UUIDv4 generator
   * @param clock UTC clock for creation timestamps
   * @return configured {@link StudioService}
   */
  public static StudioService create(
      StudioCreateBulkhead studioCreateBulkhead,
      StudioReadBulkhead studioReadBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      UuidGenerator uuidGenerator,
      Clock clock) {
    return new DefaultStudioService(
        studioCreateBulkhead, studioReadBulkhead, studioRegistrationSettings, uuidGenerator, clock);
  }

  @Override
  public CreateStudioResult createStudio(
      TaytAuthenticatedPrincipal principal, CreateStudioCommand command) {
    var dbCommand =
        StudioFlowSupport.toDatabaseCreateCommand(
            principal.userId(),
            uuidGenerator.nextStudioId(),
            uuidGenerator.nextPublicStudioId(),
            command.displayName(),
            command.alias(),
            command.description(),
            command.ownerEmail(),
            command.inviteToken(),
            studioRegistrationSettings,
            clock.instant());
    var outcome = studioCreateBulkhead.createStudio(dbCommand);
    var mapped =
        StudioFlowSupport.mapCreateOutcome(
            outcome,
            principal.publicId(),
            command.ownerEmail().isPresent(),
            studioRegistrationSettings.mode());
    return recordCreateOutcome(mapped);
  }

  @Override
  public ListStudiosResult listStudios(
      TaytAuthenticatedPrincipal principal, StudioPageRequest pageRequest) {
    var page =
        studioReadBulkhead.listStudios(
            principal.userId(),
            pageRequest.mineOnly(),
            pageRequest.pageSize(),
            pageRequest.pageToken().orElse(null));
    return StudioFlowSupport.toListStudiosResult(page);
  }

  @Override
  public GetStudioResult fetchStudio(
      TaytAuthenticatedPrincipal principal, StudioResourceTarget target) {
    var found =
        StudioFlowSupport.routeStudioTarget(
            target,
            publicId -> studioReadBulkhead.findStudioByPublicId(principal.userId(), publicId),
            alias -> studioReadBulkhead.findStudioByAlias(principal.userId(), alias));
    return StudioFlowSupport.toGetStudioResult(found);
  }

  private CreateStudioResult recordCreateOutcome(MappedCreateOutcome mapped) {
    if (mapped.succeeded()) {
      logger.info("{}", mapped.logMessage());
    } else {
      logger.warn("{}", mapped.logMessage());
    }
    return mapped.result();
  }
}
