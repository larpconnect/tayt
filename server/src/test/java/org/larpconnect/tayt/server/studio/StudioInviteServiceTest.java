package org.larpconnect.tayt.server.studio;

import static java.util.Arrays.deepToString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.CreateStudioInviteCommand;
import org.larpconnect.tayt.api.studio.CreateStudioInviteResponse;
import org.larpconnect.tayt.api.studio.CreateStudioInviteResult;
import org.larpconnect.tayt.api.studio.InspectStudioInviteCommand;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResponse;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResult;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResponse;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResult;
import org.larpconnect.tayt.api.studio.RevokeStudioInviteResult;
import org.larpconnect.tayt.api.studio.StudioInviteInspectionStatus;
import org.larpconnect.tayt.api.studio.StudioInvitePageRequest;
import org.larpconnect.tayt.api.studio.StudioInviteResponse;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioResponse;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.studio.CreateStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.InspectStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.RevokeStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInvitePageResult;
import org.larpconnect.tayt.database.studio.StudioInviteRecord;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.database.studio.StudioInviteState;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

@ExtendWith(MockitoExtension.class)
final class StudioInviteServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-29T03:00:00Z");
  private static final Duration INVITE_TTL = Duration.ofDays(14);
  private static final Instant EXPIRES_AT = NOW.plus(INVITE_TTL);
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
  private static final String RAW_TOKEN = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY";
  private static final String TOKEN_HASH = TokenDigests.sha256Base64Url(RAW_TOKEN);

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private AdminAuthRepository adminAuthRepository;
  @Mock private StudioInviteRepository studioInviteRepository;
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
  void createStudioInvite_adminCreated_hashesTokenComputesExpiryAndLogsNonSecretIds() {
    var principal = samplePrincipal();
    var inviteId = uuidGenerator.nextStudioInviteId();
    var record = sampleActiveRecord(inviteId, Optional.of("gm@example.org"), Optional.of("Cohort"));
    when(studioInviteRepository.createInvite(any()))
        .thenReturn(new CreateStudioInviteOutcome.Created(record));

    var result =
        createService()
            .createStudioInvite(
                principal,
                new CreateStudioInviteCommand(
                    Optional.of("gm@example.org"), Optional.of("Cohort")));

    assertThat(result)
        .isEqualTo(
            new CreateStudioInviteResult.Created(
                new CreateStudioInviteResponse(
                    StudioInviteFlowSupport.toStudioInviteResponse(record), RAW_TOKEN)));
    verify(studioInviteRepository)
        .createInvite(
            argThat(cmd ->
                cmd.createdByUserId().equals(principal.userId())
                    && cmd.tokenHashBase64Url().equals(TOKEN_HASH)
                    && cmd.restrictedEmail().equals(Optional.of("gm@example.org"))
                    && cmd.label().equals(Optional.of("Cohort"))
                    && cmd.createTime().equals(NOW)
                    && cmd.expireTime().equals(EXPIRES_AT)));
    assertThat(logAppender.list)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .contains("event=studio.invite.create.succeeded")
              .contains("actor_public_id=" + principal.publicId().value())
              .contains("invite_id=" + inviteId.value())
              .contains("email_restricted=true");
          assertNoSecretsInEvent(
              event,
              RAW_TOKEN,
              TOKEN_HASH,
              "gm@example.org",
              "Cohort",
              principal.userId().value().toString());
        });
  }

  @Test
  void createStudioInvite_nonAdminForbidden_returnsForbiddenAndLogsWithoutSecretLeakage() {
    var principal = samplePrincipal();
    when(studioInviteRepository.createInvite(any()))
        .thenReturn(new CreateStudioInviteOutcome.Forbidden());

    var result =
        createService()
            .createStudioInvite(
                principal,
                new CreateStudioInviteCommand(
                    Optional.of("secret@example.org"), Optional.of("Private note")));

    assertThat(result)
        .isEqualTo(
            new CreateStudioInviteResult.Forbidden(
                "Only Instance Admins may manage Studio invites"));
    assertThat(logAppender.list)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.WARN);
          assertThat(event.getFormattedMessage())
              .contains("event=studio.invite.create.forbidden")
              .contains("actor_public_id=" + principal.publicId().value())
              .contains("reason=instance_admin_required");
          assertNoSecretsInEvent(
              event,
              RAW_TOKEN,
              TOKEN_HASH,
              "secret@example.org",
              "Private note",
              principal.userId().value().toString());
        });
  }

  @Test
  void listStudioInvites_allStatesAndPagination_mapToApiResponses() {
    var principal = samplePrincipal();
    var studioPublicId = uuidGenerator.nextPublicStudioId();
    var invites = sampleAllStateInvites(studioPublicId);
    when(studioInviteRepository.listInvites(principal.userId(), 20, Optional.empty(), NOW))
        .thenReturn(new StudioInvitePageResult.Page(invites, Optional.of("cursor-2")));
    when(studioInviteRepository.listInvites(principal.userId(), 10, Optional.of("cursor-2"), NOW))
        .thenReturn(new StudioInvitePageResult.Page(ImmutableList.of(), Optional.empty()));

    var service = createService();
    var page1 =
        service.listStudioInvites(principal, new StudioInvitePageRequest(20, Optional.empty()));
    var page1Response = ((ListStudioInvitesResult.Success) page1).response();
    assertThat(page1Response.nextPageToken()).isEqualTo("cursor-2");
    assertThat(page1Response.studioInvites()).hasSize(4);
    assertThat(page1Response.studioInvites().get(0).name())
        .isEqualTo(StudioInviteResponse.canonicalName(invites.get(0).id()));
    assertThat(page1Response.studioInvites().get(1).redeemedStudio())
        .isEqualTo(StudioResponse.canonicalName(studioPublicId));
    assertThat(page1Response.studioInvites().get(1).redeemedStudioAlias())
        .isEqualTo(StudioAlias.parse("emerald-troupe"));

    var page2 =
        service.listStudioInvites(
            principal, new StudioInvitePageRequest(10, Optional.of("cursor-2")));
    assertThat(page2)
        .isEqualTo(
            new ListStudioInvitesResult.Success(
                new ListStudioInvitesResponse(ImmutableList.of(), "")));
    assertThat(logAppender.list).isEmpty();
  }

  @Test
  void listStudioInvites_invalidPageTokenAndForbidden_mapAndAuditCleanly() {
    var principal = samplePrincipal();
    when(studioInviteRepository.listInvites(principal.userId(), 10, Optional.of("bad"), NOW))
        .thenReturn(new StudioInvitePageResult.InvalidPageToken());
    when(studioInviteRepository.listInvites(principal.userId(), 5, Optional.empty(), NOW))
        .thenReturn(new StudioInvitePageResult.Forbidden());

    var service = createService();
    assertThat(
            service.listStudioInvites(
                principal, new StudioInvitePageRequest(10, Optional.of("bad"))))
        .isEqualTo(new ListStudioInvitesResult.BadRequest("Invalid pageToken"));
    assertThat(
            service.listStudioInvites(principal, new StudioInvitePageRequest(5, Optional.empty())))
        .isEqualTo(
            new ListStudioInvitesResult.Forbidden(
                "Only Instance Admins may manage Studio invites"));
    assertThat(logAppender.list)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.WARN);
          assertThat(event.getFormattedMessage())
              .contains("event=studio.invite.list.forbidden")
              .contains("actor_public_id=" + principal.publicId().value());
          assertNoSecretsInEvent(event, principal.userId().value().toString());
        });
  }

  @Test
  void revokeStudioInvite_allOutcomes_mapExhaustivelyAndLogNonPiiAudit() {
    var principal = samplePrincipal();
    var inviteId = uuidGenerator.nextStudioInviteId();
    var revokedRecord = sampleRevokedRecord(inviteId);
    when(studioInviteRepository.revokeInvite(principal.userId(), inviteId, NOW))
        .thenReturn(new RevokeStudioInviteOutcome.Revoked(revokedRecord))
        .thenReturn(new RevokeStudioInviteOutcome.Forbidden())
        .thenReturn(new RevokeStudioInviteOutcome.NotFound())
        .thenReturn(new RevokeStudioInviteOutcome.AlreadyRedeemed());

    var service = createService();
    assertThat(service.revokeStudioInvite(principal, inviteId))
        .isEqualTo(
            new RevokeStudioInviteResult.Revoked(
                StudioInviteFlowSupport.toStudioInviteResponse(revokedRecord)));
    assertThat(service.revokeStudioInvite(principal, inviteId))
        .isEqualTo(
            new RevokeStudioInviteResult.Forbidden(
                "Only Instance Admins may manage Studio invites"));
    assertThat(service.revokeStudioInvite(principal, inviteId))
        .isEqualTo(new RevokeStudioInviteResult.NotFound("Studio invite was not found."));
    assertThat(service.revokeStudioInvite(principal, inviteId))
        .isEqualTo(
            new RevokeStudioInviteResult.Conflict(
                "Studio invite has already been redeemed and cannot be revoked."));

    assertThat(logAppender.list).hasSize(4);
    assertThat(logAppender.list.getFirst().getLevel()).isEqualTo(Level.INFO);
    assertThat(logAppender.list.getFirst().getFormattedMessage())
        .contains("event=studio.invite.revoke.succeeded")
        .contains("invite_id=" + inviteId.value());
    assertThat(logAppender.list.subList(1, 4))
        .allSatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.WARN);
          assertThat(event.getFormattedMessage()).contains("invite_id=" + inviteId.value());
          assertNoSecretsInEvent(event, principal.userId().value().toString());
        });
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "short",
        "not-a-valid-invite-token",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA+",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA/",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA ",
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"
      })
  void inspectStudioInvite_malformedOrNonCanonicalTokens_bypassDatabaseAndWarnWithoutSecrets(
      String candidateToken) {
    var principal = samplePrincipal();

    var result =
        createService()
            .inspectStudioInvite(principal, new InspectStudioInviteCommand(candidateToken));

    assertThat(result)
        .isEqualTo(
            new InspectStudioInviteResult.Inspected(
                new InspectStudioInviteResponse(StudioInviteInspectionStatus.INVALID_TOKEN, null)));
    verifyNoInteractions(studioInviteRepository);
    assertThat(logAppender.list)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.WARN);
          assertThat(event.getFormattedMessage())
              .isEqualTo(
                  "event=studio.invite.inspect.rejected reason=invalid_token actor_public_id="
                      + principal.publicId().value());
          assertNoSecretsInEvent(event, candidateToken, principal.userId().value().toString());
        });
  }

  @Test
  void inspectStudioInvite_validCanonicalToken_mapsAllSixOutcomesAndLogsOnlySecurityRejections() {
    var principal = samplePrincipal();
    when(studioInviteRepository.inspectInvite(principal.userId(), TOKEN_HASH, NOW))
        .thenReturn(new InspectStudioInviteOutcome.Usable(EXPIRES_AT))
        .thenReturn(new InspectStudioInviteOutcome.EmailMismatch())
        .thenReturn(new InspectStudioInviteOutcome.Expired())
        .thenReturn(new InspectStudioInviteOutcome.AlreadyRedeemed())
        .thenReturn(new InspectStudioInviteOutcome.Revoked())
        .thenReturn(new InspectStudioInviteOutcome.InvalidToken());

    var service = createService();
    var command = new InspectStudioInviteCommand(RAW_TOKEN);
    assertThat(service.inspectStudioInvite(principal, command))
        .isEqualTo(
            new InspectStudioInviteResult.Inspected(
                new InspectStudioInviteResponse(StudioInviteInspectionStatus.USABLE, EXPIRES_AT)));
    for (var expectedStatus :
        ImmutableList.of(
            StudioInviteInspectionStatus.EMAIL_MISMATCH,
            StudioInviteInspectionStatus.EXPIRED,
            StudioInviteInspectionStatus.ALREADY_REDEEMED,
            StudioInviteInspectionStatus.REVOKED,
            StudioInviteInspectionStatus.INVALID_TOKEN)) {
      assertThat(service.inspectStudioInvite(principal, command))
          .isEqualTo(
              new InspectStudioInviteResult.Inspected(
                  new InspectStudioInviteResponse(expectedStatus, null)));
    }
    assertThat(logAppender.list).hasSize(2);
    assertThat(logAppender.list.get(0).getLevel()).isEqualTo(Level.WARN);
    assertThat(logAppender.list.get(0).getFormattedMessage())
        .isEqualTo(
            "event=studio.invite.inspect.rejected reason=email_mismatch actor_public_id="
                + principal.publicId().value());
    assertThat(logAppender.list.get(1).getLevel()).isEqualTo(Level.WARN);
    assertThat(logAppender.list.get(1).getFormattedMessage())
        .isEqualTo(
            "event=studio.invite.inspect.rejected reason=invalid_token actor_public_id="
                + principal.publicId().value());
    assertThat(logAppender.list)
        .allSatisfy(event ->
            assertNoSecretsInEvent(
                event, RAW_TOKEN, TOKEN_HASH, principal.userId().value().toString()));
  }

  private StudioInviteService createService() {
    var adminBulkhead = AdminAuthBulkhead.create(adminAuthRepository);
    var inviteBulkhead = StudioInviteBulkhead.create(adminBulkhead, studioInviteRepository);
    var inspectBulkhead = StudioInviteInspectBulkhead.create(adminBulkhead, studioInviteRepository);
    var settings =
        new StudioRegistrationSettings(
            StudioRegistrationMode.INVITE_ONLY, 3, 1, INVITE_TTL, 3, 1, 1, 1, 1);
    return DefaultStudioInviteService.create(
        inviteBulkhead,
        inspectBulkhead,
        settings,
        new FixedTokenGenerator(RAW_TOKEN),
        uuidGenerator,
        FIXED_CLOCK);
  }

  private StudioInviteRecord sampleActiveRecord(
      StudioInviteId inviteId, Optional<String> email, Optional<String> label) {
    return new StudioInviteRecord(
        inviteId,
        StudioInviteState.ACTIVE,
        NOW,
        EXPIRES_AT,
        email,
        label,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private ImmutableList<StudioInviteRecord> sampleAllStateInvites(PublicStudioId studioPublicId) {
    var active =
        sampleActiveRecord(uuidGenerator.nextStudioInviteId(), Optional.empty(), Optional.empty());
    var redeemed =
        new StudioInviteRecord(
            uuidGenerator.nextStudioInviteId(),
            StudioInviteState.REDEEMED,
            NOW.minusSeconds(300),
            EXPIRES_AT,
            Optional.of("owner@example.org"),
            Optional.of("Fall batch"),
            Optional.of(NOW.minusSeconds(60)),
            Optional.empty(),
            Optional.of(studioPublicId),
            Optional.of(StudioAlias.parse("emerald-troupe")));
    var revoked = sampleRevokedRecord(uuidGenerator.nextStudioInviteId());
    var expired =
        new StudioInviteRecord(
            uuidGenerator.nextStudioInviteId(),
            StudioInviteState.EXPIRED,
            NOW.minusSeconds(900),
            NOW.minusSeconds(30),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    return ImmutableList.of(active, redeemed, revoked, expired);
  }

  private StudioInviteRecord sampleRevokedRecord(StudioInviteId inviteId) {
    return new StudioInviteRecord(
        inviteId,
        StudioInviteState.REVOKED,
        NOW.minusSeconds(300),
        EXPIRES_AT,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.of(NOW),
        Optional.empty(),
        Optional.empty());
  }

  private TaytAuthenticatedPrincipal samplePrincipal() {
    return new TaytAuthenticatedPrincipal(
        uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
  }

  private static Logger serviceLogger() {
    return (Logger) LoggerFactory.getLogger(DefaultStudioInviteService.class);
  }

  private static void assertNoSecretsInEvent(ILoggingEvent event, String... secrets) {
    var message = event.getFormattedMessage();
    var keyValues = String.valueOf(event.getKeyValuePairs());
    var args = deepToString(event.getArgumentArray());
    for (var secret : secrets) {
      assertThat(message).doesNotContain(secret);
      assertThat(keyValues).doesNotContain(secret);
      assertThat(args).doesNotContain(secret);
    }
  }

  private static final class FixedTokenGenerator implements OpaqueTokenGenerator {
    private final String token;

    private FixedTokenGenerator(String token) {
      this.token = token;
    }

    @Override
    public String nextToken() {
      return token;
    }

    @Override
    public String nextToken(int byteLength) {
      return token;
    }
  }
}
