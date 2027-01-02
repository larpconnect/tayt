package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class StudioRequestDeserializersTest {
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final JsonMapper trailingDisabledMapper =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

  @Test
  void
      createStudioRequestPayload_validMinimalFullNullOptionalAndNestedArray_deserializesStrictly() {
    var minimalJson = "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\"}";
    var nullOptionalJson =
        "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\","
            + "\"description\":null,\"requestNote\":null}";
    var fullJson =
        "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\","
            + "\"description\":\"Chamber larps\",\"requestNote\":\"Monthly Seattle runs\"}";

    assertThat(
            TestOpenApiValidators.validateComponentSchema(
                "CreateStudioRequestPayload", minimalJson))
        .isEmpty();
    assertThat(
            TestOpenApiValidators.validateComponentSchema(
                "CreateStudioRequestPayload", nullOptionalJson))
        .isEmpty();
    assertThat(
            TestOpenApiValidators.validateComponentSchema("CreateStudioRequestPayload", fullJson))
        .isEmpty();

    assertThat(jsonMapper.readValue(minimalJson, CreateStudioRequestPayload.class))
        .isEqualTo(new CreateStudioRequestPayload("Lantern Guild", "lantern-guild", null, null));
    assertThat(jsonMapper.readValue(nullOptionalJson, CreateStudioRequestPayload.class))
        .isEqualTo(new CreateStudioRequestPayload("Lantern Guild", "lantern-guild", null, null));
    assertThat(jsonMapper.readValue(fullJson, CreateStudioRequestPayload.class))
        .isEqualTo(
            new CreateStudioRequestPayload(
                "Lantern Guild", "lantern-guild", "Chamber larps", "Monthly Seattle runs"));
    assertThat(
            trailingDisabledMapper.readValue(
                "[" + minimalJson + "]", CreateStudioRequestPayload[].class))
        .containsExactly(
            new CreateStudioRequestPayload("Lantern Guild", "lantern-guild", null, null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "null",
        "[]",
        "\"string\"",
        "123",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":\"nope\"}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":123}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":null}",
        "{\"displayName\":\"A\",\"displayName\":\"B\",\"alias\":\"abc\"}",
        "{\"displayName\":null,\"alias\":\"abc\"}",
        "{\"displayName\":\"A\",\"alias\":null}",
        "{\"displayName\":123,\"alias\":\"abc\"}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"description\":123}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"requestNote\":true}",
        "{\"displayName\":\"A\",\"alias\":\"abc\"} {}",
        "{\"displayName\":\"A\""
      })
  void createStudioRequestPayload_invalidJson_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, CreateStudioRequestPayload.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> trailingDisabledMapper.readValue(rawJson, CreateStudioRequestPayload.class))
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void rejectStudioRequestPayload_validEmptyNullAndPopulated_deserializesAndRedactsPrivateReason() {
    var emptyJson = "{}";
    var nullFieldsJson = "{\"sharedReason\":null,\"privateReason\":null}";
    var fullJson =
        "{\"sharedReason\":\"Please clarify troupe name\",\"privateReason\":\"Secret ticket #42\"}";

    assertThat(
            TestOpenApiValidators.validateComponentSchema("RejectStudioRequestPayload", emptyJson))
        .isEmpty();
    assertThat(
            TestOpenApiValidators.validateComponentSchema(
                "RejectStudioRequestPayload", nullFieldsJson))
        .isEmpty();
    assertThat(
            TestOpenApiValidators.validateComponentSchema("RejectStudioRequestPayload", fullJson))
        .isEmpty();

    assertThat(jsonMapper.readValue(emptyJson, RejectStudioRequestPayload.class))
        .isEqualTo(new RejectStudioRequestPayload(null, null));
    assertThat(jsonMapper.readValue(nullFieldsJson, RejectStudioRequestPayload.class))
        .isEqualTo(new RejectStudioRequestPayload(null, null));
    var parsed = jsonMapper.readValue(fullJson, RejectStudioRequestPayload.class);
    assertThat(parsed)
        .isEqualTo(
            new RejectStudioRequestPayload("Please clarify troupe name", "Secret ticket #42"));
    assertThat(parsed.toString())
        .contains("privateReason=[REDACTED]")
        .doesNotContain("Secret ticket #42");
    assertThat(trailingDisabledMapper.readValue("[{}]", RejectStudioRequestPayload[].class))
        .containsExactly(new RejectStudioRequestPayload(null, null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "null",
        "[]",
        "\"string\"",
        "123",
        "{\"extra\":\"nope\"}",
        "{\"extra\":null}",
        "{\"sharedReason\":\"a\",\"sharedReason\":\"b\"}",
        "{\"privateReason\":\"a\",\"privateReason\":\"b\"}",
        "{\"sharedReason\":123}",
        "{\"privateReason\":false}",
        "{} {}",
        "{\"sharedReason\":\"unclosed\""
      })
  void rejectStudioRequestPayload_invalidJson_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, RejectStudioRequestPayload.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> trailingDisabledMapper.readValue(rawJson, RejectStudioRequestPayload.class))
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void
      studioRequestActionPayload_emptyObjectAndInvalidInputs_enforcedWithoutEchoingUntrustedKeys() {
    assertThat(jsonMapper.readValue("{}", StudioRequestActionPayload.class))
        .isEqualTo(new StudioRequestActionPayload());
    assertThat(trailingDisabledMapper.readValue("[{}]", StudioRequestActionPayload[].class))
        .containsExactly(new StudioRequestActionPayload());

    assertThatThrownBy(() ->
            jsonMapper.readValue("{\"leakedCreateKey\":\"x\"}", CreateStudioRequestPayload.class))
        .isInstanceOf(JacksonException.class)
        .message()
        .doesNotContain("leakedCreateKey");
    assertThatThrownBy(() ->
            jsonMapper.readValue("{\"leakedRejectKey\":\"x\"}", RejectStudioRequestPayload.class))
        .isInstanceOf(JacksonException.class)
        .message()
        .doesNotContain("leakedRejectKey");
    assertThatThrownBy(() ->
            jsonMapper.readValue("{\"leakedActionKey\":\"x\"}", StudioRequestActionPayload.class))
        .isInstanceOf(JacksonException.class)
        .message()
        .doesNotContain("leakedActionKey");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"null", "[]", "\"str\"", "123", "true", "{\"unexpected\":1}", "{} {}", "{", ""})
  void studioRequestActionPayload_invalidJson_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, StudioRequestActionPayload.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> trailingDisabledMapper.readValue(rawJson, StudioRequestActionPayload.class))
        .isInstanceOf(JacksonException.class);
  }
}
