package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.UuidVersions;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class StudioStepAssertions {

  static final String JSON_MEDIA_TYPE = "application/json";
  static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

  private static final String STUDIO_NAME_PREFIX = "studios/";
  private static final String STUDIO_LOCATION_PREFIX = "/api/v1/studios/";
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private StudioStepAssertions() {}

  static <T> T requireRecorded(@Nullable T value, String description) {
    if (value == null) {
      throw new AssertionError("Missing " + description);
    }
    return value;
  }

  static void assertSessionPolicy(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      boolean expectedInstanceAdmin,
      String expectedMode,
      int expectedMaxOwned,
      int expectedOwnedCount,
      boolean expectedCanCreate) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    assertThat(root.path("authenticated").asBoolean(false)).isTrue();
    assertThat(root.path("user").path("instanceAdmin").asBoolean(!expectedInstanceAdmin))
        .as("user.instanceAdmin")
        .isEqualTo(expectedInstanceAdmin);
    var policy = root.path("studioRegistration");
    assertThat(policy.path("mode").asString())
        .as("studioRegistration.mode")
        .isEqualTo(expectedMode);
    assertThat(policy.path("maxOwnedStudiosPerUser").asInt(-1))
        .as("studioRegistration.maxOwnedStudiosPerUser")
        .isEqualTo(expectedMaxOwned);
    assertThat(policy.path("ownedStudioCount").asInt(-1))
        .as("studioRegistration.ownedStudioCount")
        .isEqualTo(expectedOwnedCount);
    assertThat(policy.path("canCreateStudio").asBoolean(!expectedCanCreate))
        .as("studioRegistration.canCreateStudio")
        .isEqualTo(expectedCanCreate);
  }

  static void assertSessionPolicyWithRequests(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      boolean expectedInstanceAdmin,
      String expectedMode,
      int expectedMaxOwned,
      int expectedOwnedCount,
      boolean expectedCanCreate,
      int expectedMaxOpenRequests,
      int expectedOpenRequestCount,
      boolean expectedCanRequest) {
    assertSessionPolicy(
        validator,
        response,
        expectedInstanceAdmin,
        expectedMode,
        expectedMaxOwned,
        expectedOwnedCount,
        expectedCanCreate);
    var policy = jsonMapper.readTree(response.body()).path("studioRegistration");
    assertThat(policy.path("maxOpenRequestsPerUser").asInt(-1))
        .as("studioRegistration.maxOpenRequestsPerUser")
        .isEqualTo(expectedMaxOpenRequests);
    assertThat(policy.path("openRequestCount").asInt(-1))
        .as("studioRegistration.openRequestCount")
        .isEqualTo(expectedOpenRequestCount);
    assertThat(policy.path("canRequestStudio").asBoolean(!expectedCanRequest))
        .as("studioRegistration.canRequestStudio")
        .isEqualTo(expectedCanRequest);
  }

  static StudioWireSnapshot assertValidCreatedStudio(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      String expectedDisplayName,
      String expectedAlias,
      @Nullable String expectedDescription,
      boolean expectedViewerIsAdmin) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 201, JSON_MEDIA_TYPE);
    var studio = parseAndValidateStudioNode(jsonMapper.readTree(response.body()));
    assertStudioMatches(
        studio, expectedDisplayName, expectedAlias, expectedDescription, expectedViewerIsAdmin);
    assertThat(response.header("location"))
        .as("201 Created Location header")
        .isEqualTo(STUDIO_LOCATION_PREFIX + studio.publicId());
    return studio;
  }

  static StudioWireSnapshot assertIdenticalDualStudioLookups(
      OpenApiContractValidator validator,
      HttpProbeResponse byIdResponse,
      HttpProbeResponse byAliasResponse,
      UUID expectedPublicId,
      String expectedAlias,
      String expectedDisplayName,
      @Nullable String expectedDescription,
      boolean expectedViewerIsAdmin) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, byIdResponse, 200, JSON_MEDIA_TYPE);
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, byAliasResponse, 200, JSON_MEDIA_TYPE);
    var byIdTree = jsonMapper.readTree(byIdResponse.body());
    var byAliasTree = jsonMapper.readTree(byAliasResponse.body());
    assertThat(byAliasTree)
        .as("GET /api/v1/studios/{alias} payload must match GET /api/v1/studios/{public_id}")
        .isEqualTo(byIdTree);
    var studio = parseAndValidateStudioNode(byIdTree);
    assertThat(studio.publicId()).isEqualTo(expectedPublicId);
    assertThat(studio.canonicalName()).isEqualTo(STUDIO_NAME_PREFIX + expectedPublicId);
    assertStudioMatches(
        studio, expectedDisplayName, expectedAlias, expectedDescription, expectedViewerIsAdmin);
    return studio;
  }

  static StudioPageSnapshot extractStudioPage(
      OpenApiContractValidator validator, HttpProbeResponse response) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, 200, JSON_MEDIA_TYPE);
    var root = jsonMapper.readTree(response.body());
    var studiosNode = root.path("studios");
    assertThat(studiosNode.isArray()).as("studios array").isTrue();
    var studios = ImmutableList.<StudioWireSnapshot>builder();
    for (var item : studiosNode) {
      studios.add(parseAndValidateStudioNode(item));
    }
    assertThat(root.has("nextPageToken")).as("nextPageToken field present").isTrue();
    return new StudioPageSnapshot(studios.build(), root.path("nextPageToken").asString());
  }

  static void assertStudioProblemResponse(
      OpenApiContractValidator validator, HttpProbeResponse response, int expectedStatus) {
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator, response, expectedStatus, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(response, expectedStatus);
  }

  static void assertWorkspaceStudioCardPresent(
      ComposeStudioBrowserSupport.WorkspaceStudiosSnapshot workspace,
      String expectedDisplayName,
      String expectedAlias,
      @Nullable String expectedDescription) {
    assertThat(workspace.severeConsoleErrors()).as("Chromium console errors").isEmpty();
    assertThat(workspace.studios())
        .as("rendered workspace studio cards")
        .anySatisfy(card -> {
          assertThat(card.displayName()).isEqualTo(expectedDisplayName);
          assertThat(card.alias()).isEqualTo(expectedAlias);
          if (expectedDescription == null) {
            assertThat(card.description()).isNull();
          } else {
            assertThat(card.description()).isEqualTo(expectedDescription);
          }
        });
  }

  static StudioWireSnapshot parseStudioPayload(String responseBody) {
    return parseAndValidateStudioNode(jsonMapper.readTree(responseBody));
  }

  static void assertSelfServePaginationAndConcurrentQuota(
      OpenApiContractValidator validator,
      StudioApiHttpSupport.SelfServeProbeBatch batch,
      String firstSelfServeAlias,
      UUID secondStudioPublicId,
      String secondStudioDisplayName,
      String secondStudioAlias,
      String bobStudioAlias) {
    var page1 = extractStudioPage(validator, batch.directoryPage1());
    var page2 = extractStudioPage(validator, batch.directoryPage2());
    assertThat(page1.studios()).hasSize(2);
    assertThat(page1.nextPageToken()).isNotEmpty();
    assertThat(page2.studios()).hasSize(1);
    assertThat(page2.nextPageToken()).isEmpty();
    assertDirectoryAndMinePages(
        validator,
        page1,
        page2,
        batch.mineListResponse(),
        firstSelfServeAlias,
        secondStudioAlias,
        bobStudioAlias);
    assertIdenticalDualStudioLookups(
        validator,
        batch.byPublicIdResponse(),
        batch.byAliasResponse(),
        secondStudioPublicId,
        secondStudioAlias,
        secondStudioDisplayName,
        null,
        true);
    assertStudioProblemResponse(validator, batch.byInternalUuidV7Response(), 400);
    assertStudioProblemResponse(validator, batch.missingStudioResponse(), 404);
    assertConcurrentQuotaResponses(validator, batch.concurrentQuotaResponses());
  }

  private static void assertDirectoryAndMinePages(
      OpenApiContractValidator validator,
      StudioPageSnapshot page1,
      StudioPageSnapshot page2,
      HttpProbeResponse mineListResponse,
      String firstSelfServeAlias,
      String secondStudioAlias,
      String bobStudioAlias) {
    var allDirectory =
        ImmutableList.<StudioWireSnapshot>builder()
            .addAll(page1.studios())
            .addAll(page2.studios())
            .build();
    assertThat(allDirectory)
        .extracting(StudioWireSnapshot::alias)
        .containsExactlyInAnyOrder(firstSelfServeAlias, secondStudioAlias, bobStudioAlias);
    assertThat(
            allDirectory.stream()
                .filter(studio -> bobStudioAlias.equals(studio.alias()))
                .findFirst()
                .orElseThrow()
                .viewerIsStudioAdmin())
        .isFalse();
    var minePage = extractStudioPage(validator, mineListResponse);
    assertThat(minePage.studios())
        .extracting(StudioWireSnapshot::alias)
        .containsExactlyInAnyOrder(firstSelfServeAlias, secondStudioAlias);
    assertThat(minePage.studios())
        .allSatisfy(studio -> assertThat(studio.viewerIsStudioAdmin()).isTrue());
  }

  private static void assertConcurrentQuotaResponses(
      OpenApiContractValidator validator, ImmutableList<HttpProbeResponse> responses) {
    assertThat(responses).hasSize(2);
    assertThat(responses.stream().map(HttpProbeResponse::statusCode).toList())
        .containsExactlyInAnyOrder(201, 409);
    for (var response : responses) {
      if (response.statusCode() == 201) {
        ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
            validator, response, 201, JSON_MEDIA_TYPE);
      } else {
        assertStudioProblemResponse(validator, response, 409);
      }
    }
  }

  static StudioWireSnapshot parseAndValidateStudioNode(JsonNode node) {
    var name = node.path("name").asString();
    assertThat(name).as("Studio canonical AIP name").startsWith(STUDIO_NAME_PREFIX);
    var publicId = UUID.fromString(name.substring(STUDIO_NAME_PREFIX.length()));
    assertThat(UuidVersions.isVersion(publicId, UuidVersions.VERSION_4))
        .as("Studio public_id must be RFC 9562 UUIDv4")
        .isTrue();
    var alias = node.path("alias").asString();
    assertThat(alias).as("Studio alias").isNotBlank();
    var displayName = node.path("displayName").asString();
    assertThat(displayName).as("Studio displayName").isNotBlank();
    @Nullable String description =
        node.has("description") ? node.path("description").asString() : null;
    var viewerIsAdmin = node.path("viewerIsStudioAdmin").asBoolean();
    assertThat(Instant.parse(node.path("createTime").asString())).isNotNull();
    assertThat(Instant.parse(node.path("updateTime").asString())).isNotNull();
    return new StudioWireSnapshot(publicId, name, alias, displayName, description, viewerIsAdmin);
  }

  private static void assertStudioMatches(
      StudioWireSnapshot studio,
      String expectedDisplayName,
      String expectedAlias,
      @Nullable String expectedDescription,
      boolean expectedViewerIsAdmin) {
    assertThat(studio.displayName()).as("Studio displayName").isEqualTo(expectedDisplayName);
    assertThat(studio.alias()).as("Studio alias").isEqualTo(expectedAlias);
    if (expectedDescription == null) {
      assertThat(studio.description()).as("omitted Studio description").isNull();
    } else {
      assertThat(studio.description()).as("Studio description").isEqualTo(expectedDescription);
    }
    assertThat(studio.viewerIsStudioAdmin())
        .as("Studio viewerIsStudioAdmin")
        .isEqualTo(expectedViewerIsAdmin);
  }

  @Immutable
  record StudioWireSnapshot(
      UUID publicId,
      String canonicalName,
      String alias,
      String displayName,
      @Nullable String description,
      boolean viewerIsStudioAdmin) {}

  @Immutable
  record StudioPageSnapshot(ImmutableList<StudioWireSnapshot> studios, String nextPageToken) {}
}
