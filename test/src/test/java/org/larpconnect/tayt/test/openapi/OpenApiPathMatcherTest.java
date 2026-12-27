package org.larpconnect.tayt.test.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.test.openapi.OpenApiPathMatcher.MatchResult;

final class OpenApiPathMatcherTest {
  private static final OpenApiRoute LITERAL_ME_PROFILE =
      new OpenApiRoute("GET", "/api/v1/users/me/profile");
  private static final OpenApiRoute TEMPLATED_GET_PROFILE =
      new OpenApiRoute("GET", "/api/v1/users/{user}/profile");
  private static final OpenApiRoute TEMPLATED_PATCH_PROFILE =
      new OpenApiRoute("PATCH", "/api/v1/users/{user}/profile");
  private static final OpenApiRoute COMPLETE_ONBOARDING =
      new OpenApiRoute("POST", "/api/v1/users/{user}:completeOnboarding");
  private static final OpenApiRoute REVOKE_SESSIONS =
      new OpenApiRoute("POST", "/api/v1/users/{user}/sessions:revokeAll");
  private static final OpenApiRoute GET_PRONOUN_PRESET =
      new OpenApiRoute("GET", "/api/v1/pronounPresets/{pronounPreset}");
  private static final OpenApiRoute NESTED_EVENT =
      new OpenApiRoute("GET", "/api/v1/studios/{studio}/events/{event}");

  private final OpenApiPathMatcher matcher =
      OpenApiPathMatcher.compile(
          ImmutableSet.of(
              LITERAL_ME_PROFILE,
              TEMPLATED_GET_PROFILE,
              TEMPLATED_PATCH_PROFILE,
              COMPLETE_ONBOARDING,
              REVOKE_SESSIONS,
              GET_PRONOUN_PRESET,
              NESTED_EVENT));

  @Test
  void resolve_emptyRouteSet_returnsUnmatched() {
    var emptyMatcher = OpenApiPathMatcher.compile(ImmutableSet.of());

    assertThat(emptyMatcher.resolve(new OpenApiRoute("GET", "/healthz")))
        .isEqualTo(new MatchResult.Unmatched());
  }

  @Test
  void resolve_exactLiteralRoute_takesPrecedenceOverTemplatedRoute() {
    assertThat(matcher.resolve(new OpenApiRoute("GET", "/api/v1/users/me/profile")))
        .isEqualTo(new MatchResult.Exact(LITERAL_ME_PROFILE));
    assertThat(
            matcher.resolve(
                new OpenApiRoute(
                    "GET", "/api/v1/users/550e8400-e29b-41d4-a716-446655440000/profile")))
        .isEqualTo(new MatchResult.Matched(TEMPLATED_GET_PROFILE));
  }

  @Test
  void resolve_wholeSegmentParametersAndLiteralColonSegments_matchesExpectedTemplate() {
    assertThat(matcher.resolve(new OpenApiRoute("PATCH", "/api/v1/users/me/profile")))
        .isEqualTo(new MatchResult.Matched(TEMPLATED_PATCH_PROFILE));
    assertThat(
            matcher.resolve(
                new OpenApiRoute(
                    "GET", "/api/v1/pronounPresets/01900000-0000-7000-8000-000000000001")))
        .isEqualTo(new MatchResult.Matched(GET_PRONOUN_PRESET));
    assertThat(matcher.resolve(new OpenApiRoute("GET", "/api/v1/studios/s1/events/e2")))
        .isEqualTo(new MatchResult.Matched(NESTED_EVENT));
    assertThat(matcher.resolve(new OpenApiRoute("POST", "/api/v1/users/me/sessions:revokeAll")))
        .isEqualTo(new MatchResult.Matched(REVOKE_SESSIONS));
  }

  @Test
  void resolve_customMethodSegment_matchesNonEmptyParamWithExactColonSuffix() {
    assertThat(matcher.resolve(new OpenApiRoute("POST", "/api/v1/users/me:completeOnboarding")))
        .isEqualTo(new MatchResult.Matched(COMPLETE_ONBOARDING));
    assertThat(
            matcher.resolve(
                new OpenApiRoute(
                    "POST",
                    "/api/v1/users/550e8400-e29b-41d4-a716-446655440000:completeOnboarding")))
        .isEqualTo(new MatchResult.Matched(COMPLETE_ONBOARDING));
  }

  @ParameterizedTest
  @CsvSource({
    "GET, /api/v1/users//profile",
    "GET, /api/v1/users/me/profile/",
    "GET, /api/v1/users/me/profile/extra",
    "GET, /api/v1/users/me",
    "GET, /api/v1/users/me/settings",
    "GET, api/v1/users/me/profile",
    "GET, /api/v1/pronounPresets/",
    "GET, /api/v1/studios/s1/events/",
    "GET, /api/v1/studios//events/e2",
    "POST, /api/v1/users/:completeOnboarding",
    "POST, /api/v1/users/a:b:completeOnboarding",
    "POST, /api/v1/users/:a:completeOnboarding",
    "POST, /api/v1/users/a::completeOnboarding",
    "POST, /api/v1/users/me:otherVerb",
    "POST, /api/v1/users/very-long-identifier-without-matching-suffix",
    "POST, /api/v1/users/me",
    "POST, /api/v1/users/me:completeOnboarding:extra",
    "DELETE, /api/v1/users/me/profile"
  })
  void resolve_emptyMismatchedOrWrongMethodPaths_returnsUnmatched(String method, String path) {
    assertThat(matcher.resolve(new OpenApiRoute(method, path)))
        .isEqualTo(new MatchResult.Unmatched());
  }

  @Test
  void resolve_ambiguousOverlappingTemplates_returnsAmbiguousCandidates() {
    var userProfile = new OpenApiRoute("GET", "/api/v1/users/{user}/profile");
    var accountProfile = new OpenApiRoute("GET", "/api/v1/users/{account}/profile");
    var memberProfile = new OpenApiRoute("GET", "/api/v1/users/{member}/profile");
    var collectionMeProfile = new OpenApiRoute("GET", "/api/v1/{collection}/me/profile");
    var sameHierarchy =
        OpenApiPathMatcher.compile(ImmutableSet.of(userProfile, accountProfile, memberProfile));
    var crossingHierarchy =
        OpenApiPathMatcher.compile(ImmutableSet.of(userProfile, collectionMeProfile));
    var expectedSameHierarchy =
        new MatchResult.Ambiguous(ImmutableList.of(userProfile, accountProfile, memberProfile));
    var expectedCrossingHierarchy =
        new MatchResult.Ambiguous(ImmutableList.of(userProfile, collectionMeProfile));

    assertThat(sameHierarchy.resolve(new OpenApiRoute("GET", "/api/v1/users/me/profile")))
        .isEqualTo(expectedSameHierarchy);
    assertThat(crossingHierarchy.resolve(new OpenApiRoute("GET", "/api/v1/users/me/profile")))
        .isEqualTo(expectedCrossingHierarchy);
    assertThat(crossingHierarchy.resolve(new OpenApiRoute("GET", "/api/v1/users/alice/profile")))
        .isEqualTo(new MatchResult.Matched(userProfile));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/users/{}/profile",
        "/api/v1/users/{user/profile",
        "/api/v1/users/user}/profile",
        "/api/v1/users/prefix{user}/profile",
        "/api/v1/users/{a{b}}/profile",
        "/api/v1/users/{user:regex}/profile",
        "/api/v1/users/{user}suffix/profile",
        "/api/v1/users/{a}{b}/profile",
        "/api/v1/users/{user}:",
        "/api/v1/users/{user}:verb{x}",
        "/api/v1/users/{user}:verb}x",
        "/api/v1/users/{user}:a:b"
      })
  void compile_malformedTemplateSegment_throwsIllegalStateException(String invalidPath) {
    var routes = ImmutableSet.of(new OpenApiRoute("GET", invalidPath));

    assertThatThrownBy(() -> OpenApiPathMatcher.compile(routes))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Unsupported OpenAPI path template segment");
  }
}
