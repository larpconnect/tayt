package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;

final class StudioInviteDtosTest {
  private static final StudioInviteId SAMPLE_INVITE_ID =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final PublicStudioId SAMPLE_STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final StudioAlias SAMPLE_ALIAS = StudioAlias.parse("emerald-troupe");
  private static final String INVITE_NAME = StudioInviteResponse.canonicalName(SAMPLE_INVITE_ID);
  private static final String STUDIO_NAME = StudioResponse.canonicalName(SAMPLE_STUDIO_ID);
  private static final String SAMPLE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private static final Instant CREATE_TIME = Instant.parse("2026-12-28T10:00:00Z");
  private static final Instant EXPIRE_TIME = Instant.parse("2027-01-04T10:00:00Z");
  private static final Instant ACTION_TIME = Instant.parse("2026-12-29T12:00:00Z");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Test
  void studioInviteResponse_allLifecycleStates_serializeClosedOpenApiValidJson() {
    var active =
        invite(StudioInviteState.ACTIVE, "director@example.org", "Emerald", null, null, null, null);
    var expired = invite(StudioInviteState.EXPIRED, null, null, null, null, null, null);
    var revoked = invite(StudioInviteState.REVOKED, null, "Revoked", null, ACTION_TIME, null, null);
    var redeemed =
        invite(
            StudioInviteState.REDEEMED,
            "director@example.org",
            "Redeemed",
            ACTION_TIME,
            null,
            STUDIO_NAME,
            SAMPLE_ALIAS);

    assertThat(active.locationUri())
        .isEqualTo(URI.create("/api/v1/studioInvites/" + SAMPLE_INVITE_ID.value()));
    assertThat(jsonMapper.writeValueAsString(expired))
        .doesNotContain("restrictedEmail")
        .doesNotContain("label")
        .doesNotContain("redeemTime")
        .doesNotContain("revokeTime");

    var listJson =
        jsonMapper.writeValueAsString(
            new ListStudioInvitesResponse(
                ImmutableList.of(active, expired, revoked, redeemed), "next-cursor"));
    contractValidator.assertValidResponse(
        "GET", "/api/v1/studioInvites", 200, "application/json", listJson);

    var revokeJson = jsonMapper.writeValueAsString(revoked);
    contractValidator.assertValidResponse(
        "POST",
        "/api/v1/studioInvites/" + SAMPLE_INVITE_ID.value() + ":revoke",
        200,
        "application/json",
        revokeJson);
  }

  @Test
  void studioInviteResponse_toString_redactsRestrictedEmailAndLabelWithoutAffectingJson() {
    var populated =
        invite(
            StudioInviteState.ACTIVE,
            "director@example.org",
            "Emerald founder secret label",
            null,
            null,
            null,
            null);
    var omitted = invite(StudioInviteState.EXPIRED, null, null, null, null, null, null);

    assertThat(populated.toString())
        .contains("restrictedEmail=[REDACTED]")
        .contains("label=[REDACTED]")
        .doesNotContain("director@example.org")
        .doesNotContain("Emerald founder secret label");
    assertThat(omitted.toString()).contains("restrictedEmail=null").contains("label=null");

    var populatedJson = jsonMapper.writeValueAsString(populated);
    assertThat(populatedJson)
        .contains("\"restrictedEmail\":\"director@example.org\"")
        .contains("\"label\":\"Emerald founder secret label\"");
  }

  @Test
  void studioInviteResponse_invalidNamesMetadataOrTimestamps_throwsIllegalArgumentException() {
    assertInvalid(() ->
        new StudioInviteResponse(
            "studioInvites/" + SAMPLE_STUDIO_ID.value(),
            StudioInviteState.ACTIVE,
            null,
            null,
            CREATE_TIME,
            EXPIRE_TIME,
            null,
            null,
            null,
            null));
    assertInvalid(
        () -> invite(StudioInviteState.ACTIVE, "UPPER@example.org", null, null, null, null, null));
    assertInvalid(
        () -> invite(StudioInviteState.ACTIVE, null, "a".repeat(256), null, null, null, null));
    assertInvalid(() -> invite(StudioInviteState.ACTIVE, null, " padded ", null, null, null, null));
    assertInvalid(
        () -> invite(StudioInviteState.ACTIVE, null, "bad\u202Elabel", null, null, null, null));
    assertInvalid(() -> invite(StudioInviteState.ACTIVE, null, "   ", null, null, null, null));
  }

  @Test
  void studioInviteResponse_invalidTimestampsOrRedeemedStudio_throwsIllegalArgumentException() {
    assertInvalid(() ->
        new StudioInviteResponse(
            INVITE_NAME,
            StudioInviteState.ACTIVE,
            null,
            null,
            CREATE_TIME,
            CREATE_TIME,
            null,
            null,
            null,
            null));
    assertInvalid(() ->
        invite(
            StudioInviteState.REDEEMED,
            null,
            null,
            CREATE_TIME.minusSeconds(1),
            null,
            STUDIO_NAME,
            SAMPLE_ALIAS));
    assertInvalid(() ->
        invite(
            StudioInviteState.REVOKED, null, null, null, CREATE_TIME.minusSeconds(1), null, null));
    assertInvalid(() ->
        invite(
            StudioInviteState.REDEEMED,
            null,
            null,
            ACTION_TIME,
            null,
            "studios/" + SAMPLE_INVITE_ID.value(),
            SAMPLE_ALIAS));
  }

  @Test
  void studioInviteResponse_inconsistentLifecycleFields_throwsIllegalArgumentException() {
    assertInvalid(() ->
        invite(StudioInviteState.REDEEMED, null, null, null, null, STUDIO_NAME, SAMPLE_ALIAS));
    assertInvalid(() ->
        invite(StudioInviteState.REDEEMED, null, null, ACTION_TIME, null, null, SAMPLE_ALIAS));
    assertInvalid(
        () -> invite(StudioInviteState.REDEEMED, null, null, ACTION_TIME, null, STUDIO_NAME, null));
    assertInvalid(() ->
        invite(
            StudioInviteState.REDEEMED,
            null,
            null,
            ACTION_TIME,
            ACTION_TIME,
            STUDIO_NAME,
            SAMPLE_ALIAS));
    assertInvalid(() -> invite(StudioInviteState.REVOKED, null, null, null, null, null, null));
    assertInvalid(
        () -> invite(StudioInviteState.REVOKED, null, null, ACTION_TIME, ACTION_TIME, null, null));
    assertInvalid(
        () -> invite(StudioInviteState.REVOKED, null, null, null, ACTION_TIME, STUDIO_NAME, null));
    assertInvalid(
        () -> invite(StudioInviteState.REVOKED, null, null, null, ACTION_TIME, null, SAMPLE_ALIAS));
    assertInvalid(
        () -> invite(StudioInviteState.ACTIVE, null, null, null, ACTION_TIME, null, null));
    assertInvalid(
        () -> invite(StudioInviteState.EXPIRED, null, null, ACTION_TIME, null, null, null));
  }

  @Test
  void createStudioInviteResponse_validAndRedactedAndNegativeListSchemaCheck() {
    var active = invite(StudioInviteState.ACTIVE, null, null, null, null, null, null);
    var created = new CreateStudioInviteResponse(active, SAMPLE_TOKEN);
    var createdJson = jsonMapper.writeValueAsString(created);

    contractValidator.assertValidResponse(
        "POST", "/api/v1/studioInvites", 201, "application/json", createdJson);
    assertThat(created.toString()).contains("inviteToken=[REDACTED]").doesNotContain(SAMPLE_TOKEN);
    assertInvalid(() -> new CreateStudioInviteResponse(active, "too-short"));
    assertInvalid(() ->
        new CreateStudioInviteResponse(active, "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"));

    var tokenLeakedList =
        "{\"studioInvites\":[{\"name\":\""
            + INVITE_NAME
            + "\",\"state\":\"ACTIVE\",\"createTime\":\"2026-12-28T10:00:00Z\","
            + "\"expireTime\":\"2027-01-04T10:00:00Z\",\"inviteToken\":\""
            + SAMPLE_TOKEN
            + "\"}],\"nextPageToken\":\"\"}";
    assertThat(
            contractValidator.validateResponse(
                "GET", "/api/v1/studioInvites", 200, "application/json", tokenLeakedList))
        .isNotEmpty();
  }

  @Test
  void inspectStudioInviteResponse_allStatusesAndNegativePiiLeakCheck() {
    var usable = new InspectStudioInviteResponse(StudioInviteInspectionStatus.USABLE, EXPIRE_TIME);
    contractValidator.assertValidResponse(
        "POST",
        "/api/v1/studioInvites:inspect",
        200,
        "application/json",
        jsonMapper.writeValueAsString(usable));
    for (var status : StudioInviteInspectionStatus.values()) {
      if (status != StudioInviteInspectionStatus.USABLE) {
        var json = jsonMapper.writeValueAsString(new InspectStudioInviteResponse(status, null));
        assertThat(json).doesNotContain("expireTime");
        contractValidator.assertValidResponse(
            "POST", "/api/v1/studioInvites:inspect", 200, "application/json", json);
      }
    }
    assertInvalid(() -> new InspectStudioInviteResponse(StudioInviteInspectionStatus.USABLE, null));
    assertInvalid(() ->
        new InspectStudioInviteResponse(StudioInviteInspectionStatus.EMAIL_MISMATCH, EXPIRE_TIME));

    var piiLeakedInspect =
        "{\"status\":\"EMAIL_MISMATCH\",\"restrictedEmail\":\"director@example.org\"}";
    assertThat(
            contractValidator.validateResponse(
                "POST", "/api/v1/studioInvites:inspect", 200, "application/json", piiLeakedInspect))
        .isNotEmpty();

    var usableMissingExpireTime = "{\"status\":\"USABLE\"}";
    assertThat(
            contractValidator.validateResponse(
                "POST",
                "/api/v1/studioInvites:inspect",
                200,
                "application/json",
                usableMissingExpireTime))
        .isNotEmpty();

    var mismatchLeakingExpireTime =
        "{\"status\":\"EMAIL_MISMATCH\",\"expireTime\":\"2027-01-04T10:00:00Z\"}";
    assertThat(
            contractValidator.validateResponse(
                "POST",
                "/api/v1/studioInvites:inspect",
                200,
                "application/json",
                mismatchLeakingExpireTime))
        .isNotEmpty();
  }

  @Test
  void commandsAndPageRequestsAndListBounds_enforceInvariants() {
    var cmd =
        new CreateStudioInviteCommand(
            Optional.of("director@example.org"), Optional.of("Emerald founder"));
    assertThat(cmd.restrictedEmail()).contains("director@example.org");
    assertThat(cmd.label()).contains("Emerald founder");
    assertInvalid(
        () -> new CreateStudioInviteCommand(Optional.of("BAD@example.org"), Optional.empty()));
    assertInvalid(
        () -> new CreateStudioInviteCommand(Optional.empty(), Optional.of("a".repeat(256))));

    var page = new StudioInvitePageRequest(20, Optional.of("cursor-1"));
    assertThat(page.pageSize()).isEqualTo(20);
    assertInvalid(() -> new StudioInvitePageRequest(0, Optional.empty()));
    assertInvalid(() -> new StudioInvitePageRequest(101, Optional.empty()));
    assertInvalid(() -> new StudioInvitePageRequest(20, Optional.of("bad token")));

    var active = invite(StudioInviteState.ACTIVE, null, null, null, null, null, null);
    var tooMany =
        IntStream.range(0, 101)
            .mapToObj(ignored -> active)
            .collect(ImmutableList.toImmutableList());
    assertInvalid(() -> new ListStudioInvitesResponse(tooMany, ""));
    assertInvalid(() -> new ListStudioInvitesResponse(ImmutableList.of(), "a".repeat(257)));
    assertInvalid(() -> new ListStudioInvitesResponse(ImmutableList.of(), "bad\ntoken"));
  }

  @Test
  void resultRecords_invalidProblemDetails_throwIllegalArgumentException() {
    assertInvalid(() -> new CreateStudioInviteResult.BadRequest(" "));
    assertInvalid(() -> new CreateStudioInviteResult.Unauthorized(" ", false));
    assertInvalid(() -> new CreateStudioInviteResult.Forbidden("Bad\nDetail"));
    assertInvalid(() -> new ListStudioInvitesResult.BadRequest(" "));
    assertInvalid(() -> new ListStudioInvitesResult.Unauthorized(" ", true));
    assertInvalid(() -> new ListStudioInvitesResult.Forbidden(" "));
    assertInvalid(() -> new RevokeStudioInviteResult.Unauthorized(" ", false));
    assertInvalid(() -> new RevokeStudioInviteResult.Forbidden(" "));
    assertInvalid(() -> new RevokeStudioInviteResult.NotFound(" "));
    assertInvalid(() -> new RevokeStudioInviteResult.Conflict(" "));
    assertInvalid(() -> new InspectStudioInviteResult.Unauthorized(" ", true));
    assertInvalid(() -> new InspectStudioInviteResult.Forbidden(" "));
  }

  private static StudioInviteResponse invite(
      StudioInviteState state,
      @Nullable String restrictedEmail,
      @Nullable String label,
      @Nullable Instant redeemTime,
      @Nullable Instant revokeTime,
      @Nullable String redeemedStudio,
      @Nullable StudioAlias redeemedStudioAlias) {
    return new StudioInviteResponse(
        INVITE_NAME,
        state,
        restrictedEmail,
        label,
        CREATE_TIME,
        EXPIRE_TIME,
        redeemTime,
        revokeTime,
        redeemedStudio,
        redeemedStudioAlias);
  }

  private static void assertInvalid(Runnable action) {
    assertThatThrownBy(action::run).isInstanceOf(IllegalArgumentException.class);
  }
}
