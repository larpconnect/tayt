package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.UuidVersions;
import org.larpconnect.tayt.common.text.MultilineText;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class ProfileStepAssertions {

  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final String X_TRACE_ID_HEADER = "X-Trace-Id";
  private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";
  private static final String PRESET_NAME_PREFIX = "pronounPresets/";

  private ProfileStepAssertions() {}

  static void assertWorkspaceProfileMatches(
      ComposeAuthBrowserSupport.SignedInViewSnapshot view,
      String expectedDisplayName,
      String expectedPrimaryEmail,
      @Nullable String expectedPronouns,
      @Nullable String expectedBackground) {
    AuthStepAssertions.assertSignedInWorkspaceValid(
        view, expectedDisplayName, expectedPrimaryEmail);
    if (expectedPronouns == null) {
      assertThat(view.pronouns()).as("cleared workspace pronouns").isNull();
    } else {
      assertThat(view.pronouns())
          .as("rendered workspace pronouns")
          .isNotNull()
          .satisfies(actual -> assertThat(actual.trim()).isEqualTo(expectedPronouns));
    }
    if (expectedBackground == null) {
      assertThat(view.background()).as("cleared workspace background").isNull();
    } else {
      assertThat(view.background())
          .as("rendered workspace multi-line background")
          .isNotNull()
          .satisfies(actual ->
              assertThat(MultilineText.normalizeLineEndings(actual.trim()))
                  .isEqualTo(expectedBackground));
    }
  }

  static void assertPersistedProfileMatches(
      ComposeProfileDatabaseInspector.PersistedProfileSnapshot snapshot,
      String expectedDisplayName,
      boolean expectedOnboarded,
      @Nullable String expectedPronouns,
      @Nullable String expectedBackground) {
    assertThat(snapshot.displayName()).as("persisted display_name").isEqualTo(expectedDisplayName);
    if (expectedOnboarded) {
      assertThat(snapshot.onboardingCompletionRowCount())
          .as("user_onboarding_completions row count")
          .isEqualTo(1);
      assertThat(snapshot.completedAt())
          .as("user_onboarding_completions.completed_at")
          .isNotBlank();
    } else {
      assertThat(snapshot.onboardingCompletionRowCount())
          .as("user_onboarding_completions row count before onboarding")
          .isZero();
    }
    assertOptionalPersistedField(
        "user_profile_pronouns",
        snapshot.pronounsRowCount(),
        snapshot.pronouns(),
        expectedPronouns);
    assertOptionalPersistedField(
        "user_profile_backgrounds",
        snapshot.backgroundRowCount(),
        snapshot.background(),
        expectedBackground);
  }

  static String assertValidOpenApiJsonWithTraceId(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      int expectedStatus,
      String expectedMediaType) {
    AuthStepAssertions.assertValidOpenApiJson(
        validator, response, expectedStatus, expectedMediaType);
    var traceId = response.header(X_TRACE_ID_HEADER);
    if (traceId == null) {
      throw new AssertionError(
          "Missing X-Trace-Id header on " + response.method() + " " + response.path());
    }
    assertThat(traceId)
        .as("X-Trace-Id header for %s %s", response.method(), response.path())
        .matches(ComposeServerLogInspector.TRACE_ID_PATTERN)
        .isNotEqualTo(ComposeServerLogInspector.ZERO_TRACE_ID);
    return traceId;
  }

  static void assertValidProfileNode(
      JsonNode profileNode,
      UUID expectedPublicUserId,
      String expectedDisplayName,
      @Nullable String expectedPronouns,
      @Nullable String expectedBackground) {
    assertThat(profileNode.path("name").asString())
        .as("canonical AIP-122 Profile name")
        .isEqualTo("users/" + expectedPublicUserId + "/profile");
    assertThat(profileNode.path("displayName").asString())
        .as("Profile displayName")
        .isEqualTo(expectedDisplayName);
    var updateTime = profileNode.path("updateTime").asString();
    assertThat(Instant.parse(updateTime)).as("RFC 3339 Profile updateTime").isNotNull();
    assertOptionalJsonField(profileNode, "pronouns", expectedPronouns);
    assertOptionalJsonField(profileNode, "background", expectedBackground);
  }

  static void assertValidProfilePayload(
      String responseBody,
      UUID expectedPublicUserId,
      String expectedDisplayName,
      @Nullable String expectedPronouns,
      @Nullable String expectedBackground) {
    assertValidProfileNode(
        jsonMapper.readTree(responseBody),
        expectedPublicUserId,
        expectedDisplayName,
        expectedPronouns,
        expectedBackground);
  }

  static String assertValidCompleteOnboardingPayload(
      String responseBody,
      UUID expectedPublicUserId,
      String expectedDisplayName,
      @Nullable String expectedPronouns,
      @Nullable String expectedBackground) {
    var root = jsonMapper.readTree(responseBody);
    assertValidProfileNode(
        root.path("profile"),
        expectedPublicUserId,
        expectedDisplayName,
        expectedPronouns,
        expectedBackground);
    var completeTime = root.path("completeTime").asString();
    assertThat(Instant.parse(completeTime)).as("RFC 3339 completeTime").isNotNull();
    return completeTime;
  }

  static ImmutableList<String> extractAndValidatePronounPresetPage(
      String responseBody, int expectedCount) {
    var root = jsonMapper.readTree(responseBody);
    var presetsNode = root.path("pronounPresets");
    assertThat(presetsNode.isArray()).as("pronounPresets array").isTrue();
    assertThat(presetsNode.size()).as("pronounPresets page size").isEqualTo(expectedCount);
    var labels = ImmutableList.<String>builder();
    for (var preset : presetsNode) {
      labels.add(assertValidPronounPresetNode(preset));
    }
    return labels.build();
  }

  static String assertValidPronounPresetPayload(
      String responseBody, String expectedPresetUuid, String expectedLabel) {
    var node = jsonMapper.readTree(responseBody);
    var label = assertValidPronounPresetNode(node);
    assertThat(node.path("name").asString()).isEqualTo(PRESET_NAME_PREFIX + expectedPresetUuid);
    assertThat(label).isEqualTo(expectedLabel);
    return label;
  }

  static String readNextPageToken(String responseBody) {
    var root = jsonMapper.readTree(responseBody);
    assertThat(root.has("nextPageToken")).as("nextPageToken field present").isTrue();
    return root.path("nextPageToken").asString();
  }

  static void assertStaleSessionCookieCleared(HttpProbeResponse response) {
    var setCookies = response.headerValues("set-cookie");
    assertThat(setCookies)
        .as("401 with stale session cookie must emit clearing Set-Cookie header")
        .anySatisfy(header -> {
          var lower = header.toLowerCase(Locale.ROOT);
          assertThat(header).startsWith(ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=;");
          assertThat(lower).contains("max-age=0");
          assertThat(lower).contains("path=/");
        });
  }

  static void assertAllProblemResponsesWithTraceId(
      OpenApiContractValidator validator,
      ImmutableList<HttpProbeResponse> responses,
      int expectedCount,
      int expectedStatus) {
    assertThat(responses).hasSize(expectedCount);
    for (var response : responses) {
      assertValidOpenApiJsonWithTraceId(
          validator, response, expectedStatus, PROBLEM_JSON_MEDIA_TYPE);
      AuthStepAssertions.assertProblemDetailStatus(response, expectedStatus);
    }
  }

  private static String assertValidPronounPresetNode(JsonNode node) {
    var name = node.path("name").asString();
    assertThat(name).startsWith(PRESET_NAME_PREFIX);
    var presetId = UUID.fromString(name.substring(PRESET_NAME_PREFIX.length()));
    assertThat(UuidVersions.isVersion(presetId, UuidVersions.VERSION_7))
        .as("PronounPreset identifier must be UUIDv7")
        .isTrue();
    var displayName = node.path("displayName").asString();
    assertThat(displayName).isNotBlank();
    return displayName;
  }

  private static void assertOptionalPersistedField(
      String tableLabel, int rowCount, @Nullable String actualValue, @Nullable String expected) {
    if (expected == null) {
      assertThat(rowCount).as("%s row count when cleared/unset", tableLabel).isZero();
      assertThat(actualValue).as("%s value when cleared/unset", tableLabel).isNull();
    } else {
      assertThat(rowCount).as("%s row count when set", tableLabel).isEqualTo(1);
      assertThat(actualValue).as("%s persisted value", tableLabel).isEqualTo(expected);
    }
  }

  private static void assertOptionalJsonField(
      JsonNode node, String fieldName, @Nullable String expected) {
    if (expected == null) {
      assertThat(node.has(fieldName))
          .as("Profile JSON must omit unset/cleared field '%s'", fieldName)
          .isFalse();
    } else {
      assertThat(node.path(fieldName).asString())
          .as("Profile JSON field '%s'", fieldName)
          .isEqualTo(expected);
    }
  }
}
