package org.larpconnect.tayt.server.studio;

import com.google.errorprone.annotations.ImmutableTypeParameter;
import java.time.Clock;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.CreateStudioInviteCommand;
import org.larpconnect.tayt.api.studio.CreateStudioInviteResult;
import org.larpconnect.tayt.api.studio.InspectStudioInviteCommand;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResult;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResult;
import org.larpconnect.tayt.api.studio.RevokeStudioInviteResult;
import org.larpconnect.tayt.api.studio.StudioInvitePageRequest;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.larpconnect.tayt.server.studio.StudioInviteFlowSupport.MappedInviteOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link StudioInviteService} orchestrating bulkhead-protected {@code @AdminDatabase}
 * Studio invite minting, pagination, revocation, and non-PII inspection under {@link
 * StudioRegistrationSettings}.
 */
public final class DefaultStudioInviteService implements StudioInviteService {
  private final Logger logger = LoggerFactory.getLogger(DefaultStudioInviteService.class);
  private final StudioInviteBulkhead studioInviteBulkhead;
  private final StudioInviteInspectBulkhead studioInviteInspectBulkhead;
  private final StudioRegistrationSettings studioRegistrationSettings;
  private final OpaqueTokenGenerator opaqueTokenGenerator;
  private final UuidGenerator uuidGenerator;
  private final Clock clock;

  private DefaultStudioInviteService(
      StudioInviteBulkhead studioInviteBulkhead,
      StudioInviteInspectBulkhead studioInviteInspectBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      OpaqueTokenGenerator opaqueTokenGenerator,
      UuidGenerator uuidGenerator,
      Clock clock) {
    this.studioInviteBulkhead = studioInviteBulkhead;
    this.studioInviteInspectBulkhead = studioInviteInspectBulkhead;
    this.studioRegistrationSettings = studioRegistrationSettings;
    this.opaqueTokenGenerator = opaqueTokenGenerator;
    this.uuidGenerator = uuidGenerator;
    this.clock = clock;
  }

  /**
   * Creates a new {@link DefaultStudioInviteService} wired with separate admin invite and
   * user-facing inspect sub-bulkheads, Studio registration policy, token generator, UUID generator,
   * and UTC clock.
   *
   * @param studioInviteBulkhead bulkhead capping Instance Admin invite operations below {@code
   *     adminAuthBulkhead}
   * @param studioInviteInspectBulkhead dedicated bulkhead capping user-facing {@code :inspect}
   *     calls below {@code adminAuthBulkhead}
   * @param studioRegistrationSettings validated Studio registration settings providing invite TTL
   * @param opaqueTokenGenerator 256-bit random Base64URL token generator
   * @param uuidGenerator RFC 9562 UUIDv7 generator
   * @param clock UTC clock for creation, expiration, revocation, and inspection timestamps
   * @return configured {@link StudioInviteService}
   */
  public static StudioInviteService create(
      StudioInviteBulkhead studioInviteBulkhead,
      StudioInviteInspectBulkhead studioInviteInspectBulkhead,
      StudioRegistrationSettings studioRegistrationSettings,
      OpaqueTokenGenerator opaqueTokenGenerator,
      UuidGenerator uuidGenerator,
      Clock clock) {
    return new DefaultStudioInviteService(
        studioInviteBulkhead,
        studioInviteInspectBulkhead,
        studioRegistrationSettings,
        opaqueTokenGenerator,
        uuidGenerator,
        clock);
  }

  @Override
  public CreateStudioInviteResult createStudioInvite(
      TaytAuthenticatedPrincipal principal, CreateStudioInviteCommand command) {
    var rawInviteToken = opaqueTokenGenerator.nextToken();
    var dbCommand =
        StudioInviteFlowSupport.toDatabaseCreateCommand(
            principal.userId(),
            uuidGenerator.nextStudioInviteId(),
            rawInviteToken,
            command.restrictedEmail(),
            command.label(),
            studioRegistrationSettings,
            clock.instant());
    var outcome = studioInviteBulkhead.createInvite(dbCommand);
    var mapped =
        StudioInviteFlowSupport.mapCreateOutcome(outcome, rawInviteToken, principal.publicId());
    return recordOutcome(mapped);
  }

  @Override
  public ListStudioInvitesResult listStudioInvites(
      TaytAuthenticatedPrincipal principal, StudioInvitePageRequest pageRequest) {
    var pageResult =
        studioInviteBulkhead.listInvites(
            principal.userId(), pageRequest.pageSize(), pageRequest.pageToken(), clock.instant());
    return recordOutcome(StudioInviteFlowSupport.mapListOutcome(pageResult, principal.publicId()));
  }

  @Override
  public RevokeStudioInviteResult revokeStudioInvite(
      TaytAuthenticatedPrincipal principal, StudioInviteId studioInviteId) {
    var outcome =
        studioInviteBulkhead.revokeInvite(principal.userId(), studioInviteId, clock.instant());
    return recordOutcome(
        StudioInviteFlowSupport.mapRevokeOutcome(outcome, principal.publicId(), studioInviteId));
  }

  @Override
  public InspectStudioInviteResult inspectStudioInvite(
      TaytAuthenticatedPrincipal principal, InspectStudioInviteCommand command) {
    var mapped =
        StudioInviteFlowSupport.routeInspectToken(
            command.inviteToken(),
            tokenHash -> inspectValidToken(principal, tokenHash),
            () -> StudioInviteFlowSupport.invalidTokenInspectOutcome(principal.publicId()));
    return recordOutcome(mapped);
  }

  private MappedInviteOutcome<InspectStudioInviteResult> inspectValidToken(
      TaytAuthenticatedPrincipal principal, String tokenHashBase64Url) {
    var outcome =
        studioInviteInspectBulkhead.inspectInvite(
            principal.userId(), tokenHashBase64Url, clock.instant());
    return StudioInviteFlowSupport.mapInspectOutcome(outcome, principal.publicId());
  }

  private <@ImmutableTypeParameter R> R recordOutcome(MappedInviteOutcome<R> mapped) {
    return StudioInviteFlowSupport.recordAuditLog(
        mapped, message -> logger.info("{}", message), message -> logger.warn("{}", message));
  }
}
