package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.UuidVersions;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.testcontainers.containers.output.OutputFrame;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class StudioRequestStepAssertions {

  static final String STUDIO_REQUEST_NAME_PREFIX = "studioRequests/";
  static final String STUDIO_REQUEST_LOCATION_PREFIX = "/api/v1/studioRequests/";
  static final String STUDIO_NAME_PREFIX = "studios/";
  static final String USER_NAME_PREFIX = "users/";

  private static final ImmutableSet<String> FORBIDDEN_REQUESTER_KEYS =
      ImmutableSet.of(
          "privateRejectionReason",
          "privateReason",
          "decidedBy",
          "decidedByEmail",
          "approvedBy",
          "rejectedBy",
          "requester",
          "requesterDisplayName",
          "requesterEmail");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private StudioRequestStepAssertions() {}

  static StudioRequestWireSnapshot assertValidCreatedStudioRequest(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      String expectedDisplayName,
      String expectedAlias,
      @Nullable String expectedDescription,
      @Nullable String expectedRequestNote) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 201, StudioStepAssertions.JSON_MEDIA_TYPE);
    var node = jsonMapper.readTree(response.body());
    assertNodeOmitsAdminOnlyKeys(node);
    var request = parseAndValidateRequestNode(node);
    assertThat(request.state()).as("created StudioRequest state").isEqualTo("PENDING");
    assertThat(request.displayName()).isEqualTo(expectedDisplayName);
    assertThat(request.alias()).isEqualTo(expectedAlias);
    assertOptionalStringField(request.description(), expectedDescription, "description");
    assertOptionalStringField(request.requestNote(), expectedRequestNote, "requestNote");
    assertThat(request.approveTime()).isNull();
    assertThat(request.rejectTime()).isNull();
    assertThat(request.cancelTime()).isNull();
    assertThat(request.sharedRejectionReason()).isNull();
    assertThat(request.approvedStudio()).isNull();
    assertThat(request.approvedStudioAlias()).isNull();
    assertThat(response.header("location"))
        .as("201 Created Location header")
        .isEqualTo(STUDIO_REQUEST_LOCATION_PREFIX + request.requestId());
    return request;
  }

  static StudioRequestWireSnapshot assertValidCancelledStudioRequest(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      UUID expectedRequestId,
      String expectedAlias) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var node = jsonMapper.readTree(response.body());
    assertNodeOmitsAdminOnlyKeys(node);
    var request = parseAndValidateRequestNode(node);
    assertThat(request.requestId()).isEqualTo(expectedRequestId);
    assertThat(request.state()).isEqualTo("CANCELLED");
    assertThat(request.alias()).isEqualTo(expectedAlias);
    assertThat(request.cancelTime()).isNotNull();
    assertThat(request.approveTime()).isNull();
    assertThat(request.rejectTime()).isNull();
    return request;
  }

  static StudioRequestWireSnapshot assertValidApprovedStudioRequest(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      UUID expectedRequestId,
      String expectedAlias,
      String expectedDecidedByEmail) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var request = parseAndValidateRequestNode(jsonMapper.readTree(response.body()));
    assertThat(request.requestId()).isEqualTo(expectedRequestId);
    assertThat(request.state()).isEqualTo("APPROVED");
    assertThat(request.approveTime()).isNotNull();
    assertThat(request.approvedStudio()).isNotNull().startsWith(STUDIO_NAME_PREFIX);
    assertThat(request.approvedStudioAlias()).isEqualTo(expectedAlias);
    assertThat(request.decidedByEmail()).isEqualTo(expectedDecidedByEmail);
    assertThat(request.decidedBy()).isNotNull().startsWith(USER_NAME_PREFIX);
    return request;
  }

  static StudioRequestWireSnapshot assertValidRejectedStudioRequest(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      UUID expectedRequestId,
      @Nullable String expectedSharedReason,
      @Nullable String expectedPrivateReason,
      String expectedDecidedByEmail) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var request = parseAndValidateRequestNode(jsonMapper.readTree(response.body()));
    assertThat(request.requestId()).isEqualTo(expectedRequestId);
    assertThat(request.state()).isEqualTo("REJECTED");
    assertThat(request.rejectTime()).isNotNull();
    assertOptionalStringField(
        request.sharedRejectionReason(), expectedSharedReason, "sharedRejectionReason");
    assertOptionalStringField(
        request.privateRejectionReason(), expectedPrivateReason, "privateRejectionReason");
    assertThat(request.decidedByEmail()).isEqualTo(expectedDecidedByEmail);
    assertThat(request.decidedBy()).isNotNull().startsWith(USER_NAME_PREFIX);
    return request;
  }

  static StudioRequestPageSnapshot extractRequesterPage(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      ImmutableList<String> forbiddenPrivateValues) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    var itemsNode = root.path("studioRequests");
    assertThat(itemsNode.isArray()).as("studioRequests array").isTrue();
    var requests = ImmutableList.<StudioRequestWireSnapshot>builder();
    for (var item : itemsNode) {
      assertNodeOmitsAdminOnlyKeys(item);
      requests.add(parseAndValidateRequestNode(item));
    }
    for (var forbidden : forbiddenPrivateValues) {
      if (!forbidden.isBlank()) {
        assertThat(response.body())
            .as("requester mine=true payload must never leak admin/private substring")
            .doesNotContainIgnoringCase(forbidden);
      }
    }
    return new StudioRequestPageSnapshot(requests.build(), readNextPageToken(root));
  }

  static StudioRequestPageSnapshot extractAdminPage(
      OpenApiContractValidator validator, HttpProbeResponse response) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, StudioStepAssertions.JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    var itemsNode = root.path("studioRequests");
    assertThat(itemsNode.isArray()).as("studioRequests array").isTrue();
    var requests = ImmutableList.<StudioRequestWireSnapshot>builder();
    for (var item : itemsNode) {
      var parsed = parseAndValidateRequestNode(item);
      assertThat(parsed.requester()).isNotNull().startsWith(USER_NAME_PREFIX);
      assertThat(parsed.requesterEmail()).isNotBlank();
      requests.add(parsed);
    }
    return new StudioRequestPageSnapshot(requests.build(), readNextPageToken(root));
  }

  static StudioRequestWireSnapshot assertConcurrentRequestRaceOutcome(
      OpenApiContractValidator validator,
      ImmutableList<HttpProbeResponse> responses,
      int expectedAttemptCount) {
    assertThat(responses).hasSize(expectedAttemptCount);
    @Nullable HttpProbeResponse winner = null;
    var conflictCount = 0;
    for (var response : responses) {
      if (response.statusCode() == 201) {
        assertThat(winner).as("at most one concurrent studio request may return 201").isNull();
        winner = response;
      } else {
        StudioStepAssertions.assertStudioProblemResponse(validator, response, 409);
        conflictCount++;
      }
    }
    var winningResponse =
        StudioStepAssertions.requireRecorded(winner, "winning 201 studio request");
    assertThat(conflictCount).isEqualTo(expectedAttemptCount - 1);
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, winningResponse, 201, StudioStepAssertions.JSON_MEDIA_TYPE);
    var node = jsonMapper.readTree(winningResponse.body());
    assertNodeOmitsAdminOnlyKeys(node);
    var parsed = parseAndValidateRequestNode(node);
    assertThat(winningResponse.header("location"))
        .isEqualTo(STUDIO_REQUEST_LOCATION_PREFIX + parsed.requestId());
    return parsed;
  }

  static void assertNegativeGuardBatch(
      OpenApiContractValidator validator, StudioRequestApiProbeBatches.NegativeGuardBatch guards) {
    guards
        .unauthenticatedResponses()
        .forEach(resp -> StudioStepAssertions.assertStudioProblemResponse(validator, resp, 401));
    guards
        .forbiddenResponses()
        .forEach(resp -> StudioStepAssertions.assertStudioProblemResponse(validator, resp, 403));
    StudioStepAssertions.assertStudioProblemResponse(
        validator, guards.unsupportedMediaResponse(), 415);
    guards
        .badRequestResponses()
        .forEach(resp -> StudioStepAssertions.assertStudioProblemResponse(validator, resp, 400));
    guards
        .notFoundResponses()
        .forEach(resp -> StudioStepAssertions.assertStudioProblemResponse(validator, resp, 404));
  }

  static void assertFinalApprovedStudioWorkspaceAndLogs(
      OpenApiContractValidator validator,
      StudioApprovalBrowserFlows.ModerationBrowserJourney journey,
      String adminEmail) {
    var fin = journey.finalVerification();
    var forbidden =
        ImmutableList.of(
            StudioApprovalBrowserFlows.PRIVATE_REJECTION_REASON,
            "SECRET-MOD-TICKET-4242",
            adminEmail);
    var mineReqs = extractRequesterPage(validator, fin.elenaMineRequestsResponse(), forbidden);
    assertThat(mineReqs.requests())
        .anySatisfy(req -> {
          assertThat(req.requestId().toString()).isEqualTo(journey.secondRequestId());
          assertThat(req.state()).isEqualTo("APPROVED");
          assertThat(req.approvedStudioAlias()).isEqualTo("lantern-guild");
        });
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        fin.finalWorkspace().studiosWorkspace(),
        "Lantern Guild Troupe",
        "lantern-guild",
        "Full troupe chamber larps");
    StudioStepAssertions.assertWorkspaceStudioCardPresent(
        fin.finalWorkspace().studiosWorkspace(),
        "Starlight Sidecar",
        "starlight-sidecar",
        "Invited sidecar troupe");
    assertThat(fin.finalWorkspace().hasAdminModerationDomElements()).isFalse();
    assertThat(fin.finalWorkspace().pageSource())
        .doesNotContain("SECRET-MOD-TICKET-4242")
        .doesNotContain(adminEmail);
    var fixture = ServingStackFixture.acquire();
    StudioInviteStepAssertions.assertNoTokenLeakageInLogs(
        fixture, ImmutableList.of(journey.reuseAndInvite().mintedRawInviteToken()));
    assertNoReasonLeakageInLogs(
        fixture,
        ImmutableList.of(
            StudioApprovalBrowserFlows.PRIVATE_REJECTION_REASON,
            "SECRET-MOD-TICKET-4242",
            StudioApprovalBrowserFlows.SHARED_REJECTION_REASON));
  }

  static void assertNoReasonLeakageInLogs(
      ServingStackFixture fixture, ImmutableList<String> forbiddenReasonTexts) {
    var inspection =
        ComposeServerLogInspector.inspectCurrentServerStdout(fixture.serverContainer());
    ComposeServerLogInspector.assertAllActiveServerLinesValidEcs(
        inspection, ComposeServerLogInspector.EXPECTED_SERVICE_NAME);
    ComposeServerLogInspector.assertNoSecretLeakage(inspection, forbiddenReasonTexts);
    var serverStderr = fixture.serverContainer().getLogs(OutputFrame.OutputType.STDERR);
    var haproxyLogs = fixture.haproxyContainer().getLogs();
    for (var text : forbiddenReasonTexts) {
      if (!text.isBlank()) {
        assertThat(serverStderr)
            .as("server stderr must not leak moderation reason text")
            .doesNotContain(text);
        assertThat(haproxyLogs)
            .as("haproxy logs must not leak moderation reason text")
            .doesNotContain(text);
      }
    }
  }

  static StudioRequestWireSnapshot parseAndValidateRequestNode(JsonNode node) {
    var name = node.path("name").asString();
    assertThat(name).startsWith(STUDIO_REQUEST_NAME_PREFIX);
    var requestId = UUID.fromString(name.substring(STUDIO_REQUEST_NAME_PREFIX.length()));
    assertThat(UuidVersions.isVersion(requestId, UuidVersions.VERSION_7))
        .as("StudioRequest id must be RFC 9562 UUIDv7")
        .isTrue();
    var state = node.path("state").asString();
    assertThat(state).isIn("PENDING", "APPROVED", "REJECTED", "CANCELLED");
    var displayName = node.path("displayName").asString();
    assertThat(displayName).isNotBlank();
    var alias = node.path("alias").asString();
    assertThat(alias).isNotBlank();
    final var createTime = Instant.parse(node.path("createTime").asString());
    var approvedStudio = readOptionalString(node, "approvedStudio");
    if (approvedStudio != null) {
      validatePublicIdResourceName(approvedStudio, STUDIO_NAME_PREFIX);
    }
    var requester = readOptionalString(node, "requester");
    if (requester != null) {
      validatePublicIdResourceName(requester, USER_NAME_PREFIX);
    }
    var decidedBy = readOptionalString(node, "decidedBy");
    if (decidedBy != null) {
      validatePublicIdResourceName(decidedBy, USER_NAME_PREFIX);
    }
    return new StudioRequestWireSnapshot(
        requestId,
        name,
        state,
        displayName,
        alias,
        readOptionalString(node, "description"),
        readOptionalString(node, "requestNote"),
        createTime,
        readOptionalInstant(node, "approveTime"),
        readOptionalInstant(node, "rejectTime"),
        readOptionalInstant(node, "cancelTime"),
        readOptionalString(node, "sharedRejectionReason"),
        approvedStudio,
        readOptionalString(node, "approvedStudioAlias"),
        requester,
        readOptionalString(node, "requesterDisplayName"),
        readOptionalString(node, "requesterEmail"),
        readOptionalString(node, "privateRejectionReason"),
        decidedBy,
        readOptionalString(node, "decidedByEmail"));
  }

  private static void validatePublicIdResourceName(String resourceName, String prefix) {
    assertThat(resourceName).startsWith(prefix);
    var publicId = UUID.fromString(resourceName.substring(prefix.length()));
    assertThat(UuidVersions.isVersion(publicId, UuidVersions.VERSION_4))
        .as("resource %s public ID must be RFC 9562 UUIDv4", resourceName)
        .isTrue();
  }

  private static void assertNodeOmitsAdminOnlyKeys(JsonNode node) {
    for (var key : FORBIDDEN_REQUESTER_KEYS) {
      assertThat(node.has(key))
          .as("requester-scoped StudioRequest must omit admin-only key '%s'", key)
          .isFalse();
    }
  }

  private static String readNextPageToken(JsonNode root) {
    return root.has("nextPageToken") && !root.path("nextPageToken").isNull()
        ? root.path("nextPageToken").asString()
        : "";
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
  record StudioRequestWireSnapshot(
      UUID requestId,
      String canonicalName,
      String state,
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String requestNote,
      Instant createTime,
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String sharedRejectionReason,
      @Nullable String approvedStudio,
      @Nullable String approvedStudioAlias,
      @Nullable String requester,
      @Nullable String requesterDisplayName,
      @Nullable String requesterEmail,
      @Nullable String privateRejectionReason,
      @Nullable String decidedBy,
      @Nullable String decidedByEmail) {

    @Override
    public String toString() {
      return "StudioRequestWireSnapshot[name="
          + canonicalName
          + ", state="
          + state
          + ", alias="
          + alias
          + ", privateRejectionReason=[REDACTED]]";
    }
  }

  @Immutable
  record StudioRequestPageSnapshot(
      ImmutableList<StudioRequestWireSnapshot> requests, String nextPageToken) {}
}
