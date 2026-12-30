package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.UuidVersions;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.testcontainers.containers.output.OutputFrame;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class StudioInviteStepAssertions {

  static final String STUDIO_INVITE_NAME_PREFIX = "studioInvites/";
  static final String STUDIO_INVITE_LOCATION_PREFIX = "/api/v1/studioInvites/";
  static final String STUDIO_NAME_PREFIX = "studios/";
  static final Pattern INVITE_TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{43}$");

  private static final ImmutableSet<String> ALLOWED_INSPECT_KEYS =
      ImmutableSet.of("status", "expireTime");
  private static final ImmutableSet<String> FORBIDDEN_INSPECT_PII_KEYS =
      ImmutableSet.of(
          "restrictedEmail",
          "label",
          "name",
          "createdBy",
          "createdByUserId",
          "redeemedBy",
          "redeemedByUserId",
          "revokedBy",
          "revokedByUserId",
          "inviteToken",
          "token",
          "tokenSha256",
          "tokenHash",
          "email",
          "redeemedStudio",
          "redeemedStudioAlias",
          "createTime",
          "redeemTime",
          "revokeTime");
  private static final ImmutableSet<String> FORBIDDEN_LIST_SECRET_KEYS =
      ImmutableSet.of("inviteToken", "token", "tokenSha256", "tokenHash", "token_sha256");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private StudioInviteStepAssertions() {}

  static CreatedInviteSnapshot assertValidCreatedInvite(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      @Nullable String expectedRestrictedEmail,
      @Nullable String expectedLabel) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 201, StudioStepAssertions.JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    var rawToken = root.path("inviteToken").asString();
    assertThat(INVITE_TOKEN_PATTERN.matcher(rawToken).matches())
        .as("inviteToken must be a 43-char Base64URL secret")
        .isTrue();
    var invite = parseAndValidateInviteNode(root.path("studioInvite"));
    assertThat(invite.state()).as("newly minted invite state").isEqualTo("ACTIVE");
    assertOptionalStringField(
        invite.restrictedEmail(), expectedRestrictedEmail, "studioInvite.restrictedEmail");
    assertOptionalStringField(invite.label(), expectedLabel, "studioInvite.label");
    assertThat(invite.redeemTime()).as("newly minted redeemTime").isNull();
    assertThat(invite.revokeTime()).as("newly minted revokeTime").isNull();
    assertThat(invite.redeemedStudio()).as("newly minted redeemedStudio").isNull();
    assertThat(invite.redeemedStudioAlias()).as("newly minted redeemedStudioAlias").isNull();
    assertThat(response.header("location"))
        .as("201 Created Location header")
        .isEqualTo(STUDIO_INVITE_LOCATION_PREFIX + invite.inviteId());
    return new CreatedInviteSnapshot(invite, rawToken);
  }

  static StudioInviteWireSnapshot assertValidRevokedInvite(
      OpenApiContractValidator validator, HttpProbeResponse response, UUID expectedInviteId) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    assertNodeHasNoSecretKeys(root);
    var invite = parseAndValidateInviteNode(root);
    assertThat(invite.inviteId()).as("revoked invite UUIDv7").isEqualTo(expectedInviteId);
    assertThat(invite.state()).as("revoked invite state").isEqualTo("REVOKED");
    assertThat(invite.revokeTime()).as("revoked invite revokeTime").isNotNull();
    assertThat(invite.redeemTime()).as("revoked invite redeemTime").isNull();
    return invite;
  }

  static StudioInvitePageSnapshot extractInvitePage(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      ImmutableList<String> mintedRawTokens) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    var invitesNode = root.path("studioInvites");
    assertThat(invitesNode.isArray()).as("studioInvites array").isTrue();
    var invites = ImmutableList.<StudioInviteWireSnapshot>builder();
    for (var item : invitesNode) {
      assertNodeHasNoSecretKeys(item);
      invites.add(parseAndValidateInviteNode(item));
    }
    assertBodyContainsNoRawTokens(response.body(), mintedRawTokens);
    var nextPageToken =
        root.has("nextPageToken") && !root.path("nextPageToken").isNull()
            ? root.path("nextPageToken").asString()
            : "";
    return new StudioInvitePageSnapshot(invites.build(), nextPageToken);
  }

  static @Nullable Instant assertValidInspectResponse(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      String expectedStatus,
      ImmutableList<String> forbiddenPiiValues) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    assertThat(root.isObject()).as(":inspect payload must be a JSON object").isTrue();
    assertThat(root.path("status").asString()).as(":inspect status").isEqualTo(expectedStatus);
    assertInspectKeysNonPii(root);
    assertRawBodyContainsNoPii(response.body(), forbiddenPiiValues);
    if ("USABLE".equals(expectedStatus)) {
      assertThat(root.has("expireTime")).as("USABLE :inspect must include expireTime").isTrue();
      return Instant.parse(root.path("expireTime").asString());
    }
    assertThat(root.has("expireTime"))
        .as("non-USABLE :inspect status %s must omit expireTime", expectedStatus)
        .isFalse();
    assertThat(root.size()).as("non-USABLE :inspect payload must contain only status").isEqualTo(1);
    return null;
  }

  static StudioStepAssertions.StudioWireSnapshot assertConcurrentRedemptionOutcome(
      OpenApiContractValidator validator,
      ImmutableList<HttpProbeResponse> responses,
      int expectedAttemptCount) {
    assertThat(responses).as("concurrent redemption responses").hasSize(expectedAttemptCount);
    @Nullable HttpProbeResponse winner = null;
    var conflictCount = 0;
    for (var response : responses) {
      if (response.statusCode() == 201) {
        assertThat(winner).as("at most one concurrent redemption may return 201").isNull();
        winner = response;
      } else {
        StudioStepAssertions.assertStudioProblemResponse(validator, response, 409);
        conflictCount++;
      }
    }
    var winningResponse = StudioStepAssertions.requireRecorded(winner, "winning 201 redemption");
    assertThat(conflictCount)
        .as("losing concurrent redemption 409 count")
        .isEqualTo(expectedAttemptCount - 1);
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, winningResponse, 201, StudioStepAssertions.JSON_MEDIA_TYPE);
    var studio = StudioStepAssertions.parseStudioPayload(winningResponse.body());
    assertThat(winningResponse.header("location"))
        .as("winning redemption Location header")
        .isEqualTo("/api/v1/studios/" + studio.publicId());
    return studio;
  }

  static void assertNoTokenLeakageInLogs(
      ServingStackFixture fixture, ImmutableList<String> rawInviteTokens) {
    var inspection =
        ComposeServerLogInspector.inspectCurrentServerStdout(fixture.serverContainer());
    ComposeServerLogInspector.assertAllActiveServerLinesValidEcs(
        inspection, ComposeServerLogInspector.EXPECTED_SERVICE_NAME);
    ComposeServerLogInspector.assertNoSecretLeakage(inspection, rawInviteTokens);
    var serverStderr = fixture.serverContainer().getLogs(OutputFrame.OutputType.STDERR);
    var haproxyLogs = fixture.haproxyContainer().getLogs();
    for (var rawToken : rawInviteTokens) {
      if (!rawToken.isBlank()) {
        assertThat(serverStderr)
            .as("server container stderr must not leak raw invite token")
            .doesNotContain(rawToken);
        assertThat(haproxyLogs)
            .as("haproxy container logs must not leak raw invite token")
            .doesNotContain(rawToken);
      }
    }
  }

  static void assertBodyContainsNoRawTokens(
      String responseBody, ImmutableList<String> mintedRawTokens) {
    for (var rawToken : mintedRawTokens) {
      if (!rawToken.isBlank()) {
        assertThat(responseBody)
            .as("response body must not echo raw invite token")
            .doesNotContain(rawToken);
      }
    }
  }

  static void assertAdminInviteNegativeGuards(
      OpenApiContractValidator validator, StudioInviteApiProbeRecords.AdminLifecycleBatch batch) {
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.unauthMint(), 401);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.unauthList(), 401);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.unauthRevoke(), 401);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.noCsrfMint(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.noCsrfRevoke(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.nonAdminMint(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.nonAdminList(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.nonAdminRevoke(), 403);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.nonJsonMint(), 415);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.nonJsonRevoke(), 415);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.invalidLabelMint(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.controlCharLabelMint(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.invalidEmailMint(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.invalidPageSizeList(), 400);
    assertThat(batch.invalidPageTokenLists())
        .as("tampered and out-of-range pageToken probes")
        .hasSize(3);
    for (var invalidPageTokenResponse : batch.invalidPageTokenLists()) {
      StudioStepAssertions.assertStudioProblemResponse(validator, invalidPageTokenResponse, 400);
    }
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.uuidV4Revoke(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.malformedIdRevoke(), 400);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.unknownUuidV7Revoke(), 404);
  }

  static void assertUnverifiedEmailDenied(
      ServingStackFixture fixture,
      OpenApiContractValidator validator,
      StudioInviteApiProbeRecords.RedemptionBoundaryBatch batch) {
    var invite = batch.unverifiedEmailInvite();
    var forbiddenPii =
        ImmutableList.of(
            StudioInviteApiProbeBatches.UNVERIFIED_CARA_EMAIL,
            StudioInviteApiProbeBatches.UNVERIFIED_INVITE_LABEL,
            invite.invite().inviteId().toString(),
            invite.rawToken());
    assertValidInspectResponse(
        validator, batch.unverifiedEmailInspectResp(), "EMAIL_MISMATCH", forbiddenPii);
    StudioStepAssertions.assertStudioProblemResponse(
        validator, batch.unverifiedEmailRedeemResp(), 403);
    var persisted =
        ComposeStudioInviteDatabaseInspector.inspectInviteById(fixture, invite.invite().inviteId());
    assertThat(persisted.redeemedStudioId())
        .as("unverified email redemption attempt must leave invite unredeemed")
        .isNull();
    assertThat(persisted.redeemedByUserId())
        .as("unverified email redemption attempt must leave redeemedByUserId empty")
        .isNull();
  }

  static void assertCrossModeQuotaOutcome(
      OpenApiContractValidator validator, StudioInviteApiProbeRecords.CrossModeBatch batch) {
    StudioStepAssertions.assertValidCreatedStudio(
        validator, batch.adminOnlyRedeem(), "Admin Mode Studio", "admin-mode-studio", null, true);
    StudioStepAssertions.assertSessionPolicy(
        validator, batch.sessionAtQuota(), false, "SELF_SERVE", 1, 1, false);
    StudioStepAssertions.assertValidCreatedStudio(
        validator,
        batch.quotaExemptRedeem(),
        "Quota Bypass Guild",
        "quota-bypass-guild",
        null,
        true);
    StudioStepAssertions.assertSessionPolicy(
        validator, batch.sessionAfterBypass(), false, "SELF_SERVE", 1, 2, false);
    StudioStepAssertions.assertStudioProblemResponse(validator, batch.uninvitedOverQuota(), 409);
  }

  static StudioInviteWireSnapshot parseAndValidateInviteNode(JsonNode node) {
    var name = node.path("name").asString();
    assertThat(name).as("StudioInvite canonical AIP name").startsWith(STUDIO_INVITE_NAME_PREFIX);
    var inviteId = UUID.fromString(name.substring(STUDIO_INVITE_NAME_PREFIX.length()));
    assertThat(UuidVersions.isVersion(inviteId, UuidVersions.VERSION_7))
        .as("StudioInvite id must be RFC 9562 UUIDv7")
        .isTrue();
    var state = node.path("state").asString();
    assertThat(state).as("StudioInvite state").isIn("ACTIVE", "REDEEMED", "REVOKED", "EXPIRED");
    var createTime = Instant.parse(node.path("createTime").asString());
    var expireTime = Instant.parse(node.path("expireTime").asString());
    assertThat(expireTime).as("StudioInvite expireTime > createTime").isAfter(createTime);
    var redeemedStudio = readOptionalString(node, "redeemedStudio");
    if (redeemedStudio != null) {
      validateRedeemedStudioName(redeemedStudio);
    }
    return new StudioInviteWireSnapshot(
        inviteId,
        name,
        state,
        readOptionalString(node, "restrictedEmail"),
        readOptionalString(node, "label"),
        createTime,
        expireTime,
        readOptionalInstant(node, "redeemTime"),
        readOptionalInstant(node, "revokeTime"),
        redeemedStudio,
        readOptionalString(node, "redeemedStudioAlias"));
  }

  private static void validateRedeemedStudioName(String redeemedStudio) {
    assertThat(redeemedStudio).as("redeemedStudio resource name").startsWith(STUDIO_NAME_PREFIX);
    var studioPublicId = UUID.fromString(redeemedStudio.substring(STUDIO_NAME_PREFIX.length()));
    assertThat(UuidVersions.isVersion(studioPublicId, UuidVersions.VERSION_4))
        .as("redeemedStudio public ID must be RFC 9562 UUIDv4")
        .isTrue();
  }

  private static void assertInspectKeysNonPii(JsonNode root) {
    for (var propertyName : root.propertyNames()) {
      assertThat(ALLOWED_INSPECT_KEYS)
          .as(":inspect response key '%s' must be in strict non-PII allowlist", propertyName)
          .contains(propertyName);
      assertThat(FORBIDDEN_INSPECT_PII_KEYS)
          .as(":inspect response must not expose PII key '%s'", propertyName)
          .doesNotContain(propertyName);
    }
  }

  private static void assertRawBodyContainsNoPii(
      String responseBody, ImmutableList<String> forbiddenPiiValues) {
    for (var piiValue : forbiddenPiiValues) {
      if (!piiValue.isBlank()) {
        assertThat(responseBody)
            .as(":inspect raw response body must not leak sensitive or PII substring")
            .doesNotContainIgnoringCase(piiValue);
      }
    }
  }

  private static void assertNodeHasNoSecretKeys(JsonNode node) {
    for (var key : FORBIDDEN_LIST_SECRET_KEYS) {
      assertThat(node.has(key))
          .as("StudioInvite payload must not contain secret key '%s'", key)
          .isFalse();
    }
  }

  private static void assertOptionalStringField(
      @Nullable String actual, @Nullable String expected, String label) {
    if (expected == null) {
      assertThat(actual).as(label).isNull();
    } else {
      assertThat(actual).as(label).isEqualTo(expected);
    }
  }

  private static @Nullable String readOptionalString(JsonNode node, String fieldName) {
    return node.has(fieldName) && !node.path(fieldName).isNull()
        ? node.path(fieldName).asString()
        : null;
  }

  private static @Nullable Instant readOptionalInstant(JsonNode node, String fieldName) {
    var raw = readOptionalString(node, fieldName);
    return raw == null ? null : Instant.parse(raw);
  }

  @Immutable
  record StudioInviteWireSnapshot(
      UUID inviteId,
      String canonicalName,
      String state,
      @Nullable String restrictedEmail,
      @Nullable String label,
      Instant createTime,
      Instant expireTime,
      @Nullable Instant redeemTime,
      @Nullable Instant revokeTime,
      @Nullable String redeemedStudio,
      @Nullable String redeemedStudioAlias) {}

  @Immutable
  record CreatedInviteSnapshot(StudioInviteWireSnapshot invite, String rawToken) {

    @Override
    public String toString() {
      return "CreatedInviteSnapshot[invite=" + invite + ", rawToken=[REDACTED]]";
    }
  }

  @Immutable
  record StudioInvitePageSnapshot(
      ImmutableList<StudioInviteWireSnapshot> invites, String nextPageToken) {}
}
