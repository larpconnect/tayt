package org.larpconnect.tayt.api.profile;

import static java.util.Collections.nCopies;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class ProfileDtosTest {
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final EntityId PRESET_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final Instant SAMPLE_TIME = Instant.parse("2026-12-26T12:34:56Z");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final JsonMapper trailingDisabledMapper =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Test
  void profileResponse_fullAndMinimal_serializesOpenApiValidJsonOmittingNullOptionals() {
    var full =
        new ProfileResponse(
            ProfileResponse.canonicalName(PUBLIC_USER_ID),
            "Alice Vane",
            "she/they",
            "Nordic larp player.\nHappy to NPC.",
            SAMPLE_TIME);
    var minimal =
        new ProfileResponse(
            ProfileResponse.canonicalName(PUBLIC_USER_ID), "Alice Vane", null, null, SAMPLE_TIME);

    var fullJson = jsonMapper.writeValueAsString(full);
    var minimalJson = jsonMapper.writeValueAsString(minimal);

    assertThat(minimalJson).doesNotContain("pronouns").doesNotContain("background");
    assertThat(fullJson)
        .contains("\"name\":\"users/f47ac10b-58cc-4372-a567-0e02b2c3d479/profile\"")
        .contains("\"updateTime\":\"2026-12-26T12:34:56Z\"");
    contractValidator.assertValidResponse(
        "GET", "/api/v1/users/me/profile", 200, "application/json", fullJson);
    contractValidator.assertValidResponse(
        "GET", "/api/v1/users/me/profile", 200, "application/json", minimalJson);
  }

  @Test
  void profileResponse_invalidFields_throwsIllegalArgumentException() {
    var validName = ProfileResponse.canonicalName(PUBLIC_USER_ID);
    assertThatThrownBy(
            () -> new ProfileResponse("users/me/profile", "Alice", null, null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileResponse(
                "users/" + PRESET_ID.value() + "/profile", "Alice", null, null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResponse(validName, "  ", null, null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ProfileResponse(validName, "a".repeat(201), null, null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResponse(validName, "Bad\nName", null, null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ProfileResponse(validName, "Bad\u202EName", null, null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResponse(validName, "Alice", " ", null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ProfileResponse(validName, "Alice", "p".repeat(101), null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResponse(validName, "Alice", "he\nhim", null, SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResponse(validName, "Alice", null, "   ", SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ProfileResponse(validName, "Alice", null, "b".repeat(2001), SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ProfileResponse(validName, "Alice", null, "bad\u0000bio", SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ProfileResponse(validName, "Alice", null, "bad\u202Ebio", SAMPLE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void onboardingAndPresetResponses_validAndInvalid_matchOpenApiContract() {
    var profile =
        new ProfileResponse(
            ProfileResponse.canonicalName(PUBLIC_USER_ID), "Rowan", null, null, SAMPLE_TIME);
    var onboardingJson =
        jsonMapper.writeValueAsString(new CompleteOnboardingResponse(profile, SAMPLE_TIME));
    var preset =
        new PronounPresetResponse(PronounPresetResponse.canonicalName(PRESET_ID), "he/him");
    var presetJson = jsonMapper.writeValueAsString(preset);
    var listJson =
        jsonMapper.writeValueAsString(new ListPronounPresetsResponse(ImmutableList.of(preset), ""));

    contractValidator.assertValidResponse(
        "POST", "/api/v1/users/me:completeOnboarding", 200, "application/json", onboardingJson);
    contractValidator.assertValidResponse(
        "GET", "/api/v1/pronounPresets/" + PRESET_ID.value(), 200, "application/json", presetJson);
    contractValidator.assertValidResponse(
        "GET", "/api/v1/pronounPresets", 200, "application/json", listJson);

    assertThatThrownBy(
            () -> new PronounPresetResponse("pronounPresets/" + PUBLIC_USER_ID.value(), "x"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PronounPresetResponse(preset.name(), " "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new ListPronounPresetsResponse(ImmutableList.copyOf(nCopies(101, preset)), ""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListPronounPresetsResponse(ImmutableList.of(), "a".repeat(257)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListPronounPresetsResponse(ImmutableList.of(), "bad\ntoken"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void profileUpdateRequestDeserializer_validAndMalformedPayloads_enforcesClosedSchema() {
    var empty = trailingDisabledMapper.readValue("{}", ProfileUpdateRequest.class);
    var full =
        trailingDisabledMapper.readValue(
            "{\"displayName\":\"Alice\",\"pronouns\":\"she/they\",\"background\":\"Bio\"}",
            ProfileUpdateRequest.class);

    assertThat(empty).isEqualTo(new ProfileUpdateRequest(null, null, null));
    assertThat(full).isEqualTo(new ProfileUpdateRequest("Alice", "she/they", "Bio"));
    assertThatThrownBy(() -> jsonMapper.readValue("[]", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() -> jsonMapper.readValue("{\"extra\":\"no\"}", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"displayName\":\"A\",\"displayName\":\"B\"}", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> jsonMapper.readValue("{\"displayName\":123}", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> jsonMapper.readValue("{\"pronouns\":null}", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"displayName\":\"Alice\"} trailing", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"displayName\":\"Alice\"} {}", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"displayName\":\"Alice\"", ProfileUpdateRequest.class))
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void completeOnboardingRequestDeserializer_validAndMalformedPayloads_enforcesClosedSchema() {
    var minimal =
        trailingDisabledMapper.readValue(
            "{\"profile\":{\"displayName\":\"Alice\"}}", CompleteOnboardingRequest.class);
    var withMask =
        trailingDisabledMapper.readValue(
            "{\"profile\":{\"displayName\":\"Alice\"},\"updateMask\":\"displayName\"}",
            CompleteOnboardingRequest.class);

    assertThat(minimal.profile().displayName()).isEqualTo("Alice");
    assertThat(minimal.updateMask()).isNull();
    assertThat(withMask.updateMask()).isEqualTo("displayName");
    assertThatThrownBy(() -> jsonMapper.readValue("[]", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() -> jsonMapper.readValue("{}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> jsonMapper.readValue("{\"profile\":\"bad\"}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"profile\":{},\"updateMask\":42}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"profile\":{},\"extra\":\"bad\"}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"profile\":{},\"profile\":{}}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"profile\":{\"displayName\":\"Alice\"}} trailing",
                CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"profile\":{\"displayName\":\"Alice\"}} {}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"profile\":{\"displayName\":\"Alice\"}", CompleteOnboardingRequest.class))
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void profileMutation_noOpDetection_reportsExpectedState() {
    var noOp =
        new ProfileMutation(
            Optional.empty(),
            new OptionalTextChange.Unchanged(),
            new OptionalTextChange.Unchanged());
    var mutated =
        new ProfileMutation(
            Optional.of("Alice"),
            new OptionalTextChange.Set("they/them"),
            new OptionalTextChange.Clear());

    assertThat(noOp.isNoOp()).isTrue();
    assertThat(mutated.isNoOp()).isFalse();
    assertThat(
            new ProfileMutation(
                    Optional.empty(),
                    new OptionalTextChange.Clear(),
                    new OptionalTextChange.Unchanged())
                .isNoOp())
        .isFalse();
    assertThat(
            new ProfileMutation(
                    Optional.empty(),
                    new OptionalTextChange.Unchanged(),
                    new OptionalTextChange.Clear())
                .isNoOp())
        .isFalse();
  }

  @Test
  void profileMutation_invalidBounds_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> new OptionalTextChange.Set("  "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileMutation(
                Optional.of("bad\nname"),
                new OptionalTextChange.Unchanged(),
                new OptionalTextChange.Unchanged()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Set("p".repeat(101)),
                new OptionalTextChange.Unchanged()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Unchanged(),
                new OptionalTextChange.Set("b".repeat(2001))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Unchanged(),
                new OptionalTextChange.Set("bad\u0000bio")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Unchanged(),
                new OptionalTextChange.Set("bad\u202Ebio")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void pageRequestAndResultErrors_validation_enforcesTokenAndProblemDetailHygiene() {
    var token = PronounPresetPageRequest.encodePageToken(3);
    assertThat(PronounPresetPageRequest.decodePageToken(token)).hasValue(3);
    assertThat(PronounPresetPageRequest.decodePageToken("")).isEmpty();
    assertThat(PronounPresetPageRequest.decodePageToken("a".repeat(257))).isEmpty();
    assertThat(PronounPresetPageRequest.decodePageToken("%%%not-base64%%%")).isEmpty();
    assertThat(PronounPresetPageRequest.decodePageToken(encodeUtf8("wrong:3"))).isEmpty();
    assertThat(PronounPresetPageRequest.decodePageToken(encodeUtf8("offset:abc"))).isEmpty();
    assertThat(PronounPresetPageRequest.decodePageToken(encodeUtf8("offset:0"))).isEmpty();
    assertThat(PronounPresetPageRequest.decodePageToken(encodeUtf8("offset:03"))).isEmpty();

    assertThatThrownBy(() -> new PronounPresetPageRequest(0, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PronounPresetPageRequest(101, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PronounPresetPageRequest(10, -1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PronounPresetPageRequest.encodePageToken(0))
        .isInstanceOf(IllegalArgumentException.class);

    var tooLong = "d".repeat(AuthProblemResponse.MAX_DETAIL_LENGTH + 1);
    assertThatThrownBy(() -> new ProfileResult.BadRequest(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResult.Unauthorized(tooLong, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProfileResult.Forbidden("bad\ndetail"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CompleteOnboardingResult.BadRequest(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CompleteOnboardingResult.Unauthorized(" ", true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CompleteOnboardingResult.Forbidden(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListPronounPresetsResult.BadRequest(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListPronounPresetsResult.Unauthorized(" ", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new GetPronounPresetResult.Unauthorized(" ", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new GetPronounPresetResult.NotFound(" "))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static String encodeUtf8(String value) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }
}
