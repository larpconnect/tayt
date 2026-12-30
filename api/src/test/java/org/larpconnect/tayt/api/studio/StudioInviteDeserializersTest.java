package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class StudioInviteDeserializersTest {
  private static final String SAMPLE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final JsonMapper trailingDisabledMapper =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

  @Test
  void createAndInspectRequests_validJsonAndToStringRedaction_enforced() {
    var emptyCreate = jsonMapper.readValue("{}", CreateStudioInviteRequest.class);
    var fullCreate =
        jsonMapper.readValue(
            "{\"restrictedEmail\":\"director@example.org\",\"label\":\"Emerald founder\"}",
            CreateStudioInviteRequest.class);
    assertThat(emptyCreate).isEqualTo(new CreateStudioInviteRequest(null, null));
    assertThat(fullCreate)
        .isEqualTo(new CreateStudioInviteRequest("director@example.org", "Emerald founder"));

    var inspect =
        jsonMapper.readValue(
            "{\"inviteToken\":\"" + SAMPLE_TOKEN + "\"}", InspectStudioInviteRequest.class);
    var emptyInspect = jsonMapper.readValue("{}", InspectStudioInviteRequest.class);
    assertThat(inspect).isEqualTo(new InspectStudioInviteRequest(SAMPLE_TOKEN));
    assertThat(inspect.toString()).contains("inviteToken=[REDACTED]").doesNotContain(SAMPLE_TOKEN);
    assertThat(emptyInspect.toString()).contains("inviteToken=[REDACTED]");

    var inspectCommand = new InspectStudioInviteCommand(SAMPLE_TOKEN);
    assertThat(inspectCommand.toString())
        .contains("inviteToken=[REDACTED]")
        .doesNotContain(SAMPLE_TOKEN);
    assertThatThrownBy(() -> new InspectStudioInviteCommand("   "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new InspectStudioInviteCommand("a".repeat(129)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new InspectStudioInviteCommand("bad\u202Etoken"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void createAndInspectRequests_trailingTokensWithJacksonTrailingCheckDisabled_rejected() {
    assertThatThrownBy(
            () -> trailingDisabledMapper.readValue("{} {}", CreateStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("trailing");
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"inviteToken\":\"abc\"} {}", InspectStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("trailing");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[]",
        "\"string\"",
        "123",
        "{\"extra\":\"nope\"}",
        "{\"extra\":123}",
        "{\"extra\":null}",
        "{\"extra\":true}",
        "{\"extra\":{\"nested\":1}}",
        "{\"extra\":[]}",
        "{\"label\":\"a\",\"label\":\"b\"}",
        "{\"restrictedEmail\":\"a\",\"restrictedEmail\":\"b\"}",
        "{\"label\":123}",
        "{\"label\":null}",
        "{\"restrictedEmail\":true}",
        "{\"restrictedEmail\":null}",
        "{} {}",
        "{\"label\":\"unclosed\""
      })
  void createStudioInviteRequest_invalidJson_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, CreateStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[]",
        "\"string\"",
        "123",
        "{\"inviteToken\":\"a\",\"extra\":\"nope\"}",
        "{\"inviteToken\":\"a\",\"extra\":123}",
        "{\"inviteToken\":\"a\",\"extra\":null}",
        "{\"inviteToken\":\"a\",\"extra\":{\"nested\":1}}",
        "{\"inviteToken\":\"a\",\"inviteToken\":\"b\"}",
        "{\"inviteToken\":123}",
        "{\"inviteToken\":null}",
        "{\"inviteToken\":[]}",
        "{\"inviteToken\":\"a\"} {}",
        "{\"inviteToken\":\"unclosed\""
      })
  void inspectStudioInviteRequest_invalidJson_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, InspectStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void revokeStudioInviteRequest_validEmptyObjectAndNestedArray_deserializesStrictly() {
    assertThat(jsonMapper.readValue("{}", RevokeStudioInviteRequest.class))
        .isEqualTo(new RevokeStudioInviteRequest());
    assertThat(trailingDisabledMapper.readValue("{}", RevokeStudioInviteRequest.class))
        .isEqualTo(new RevokeStudioInviteRequest());
    assertThat(trailingDisabledMapper.readValue("[{}, {}]", RevokeStudioInviteRequest[].class))
        .containsExactly(new RevokeStudioInviteRequest(), new RevokeStudioInviteRequest());
  }

  @Test
  void revokeStudioInviteRequest_specificErrorMessagesAndTrailingDisabled_rejected() {
    assertThatThrownBy(() -> jsonMapper.readValue("null", RevokeStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("JSON object");
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"leakedUnexpectedField\":\"field\"}", RevokeStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Unknown request field")
        .message()
        .doesNotContain("leakedUnexpectedField");
    assertThatThrownBy(
            () -> trailingDisabledMapper.readValue("{} {}", RevokeStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("trailing");
  }

  @Test
  void createAndInspectDeserializers_unknownOrDuplicateField_doNotReflectUntrustedFieldName() {
    assertThatThrownBy(() ->
            jsonMapper.readValue("{\"leakedCreateField\":\"x\"}", CreateStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Unknown request field")
        .message()
        .doesNotContain("leakedCreateField");
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"leakedDup\":\"a\",\"leakedDup\":\"b\"}", CreateStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Unknown request field")
        .message()
        .doesNotContain("leakedDup");
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"label\":\"a\",\"label\":\"b\"}", CreateStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Duplicate or missing request field")
        .message()
        .doesNotContain("label");
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"leakedInspectField\":\"x\"}", InspectStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Unknown request field")
        .message()
        .doesNotContain("leakedInspectField");
    assertThatThrownBy(() ->
            jsonMapper.readValue(
                "{\"inviteToken\":\"a\",\"inviteToken\":\"b\"}", InspectStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Duplicate or missing request field")
        .message()
        .doesNotContain("inviteToken");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[]",
        "\"string\"",
        "123",
        "true",
        "null",
        "{\"unexpected\":\"field\"}",
        "{\"unexpected\":123}",
        "{\"unexpected\":null}",
        "{\"unexpected\":true}",
        "{\"unexpected\":{\"nested\":1}}",
        "{\"unexpected\":[]}",
        "{} {}",
        "{not-valid-json",
        "{",
        ""
      })
  void revokeStudioInviteRequest_invalidJson_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, RevokeStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class);
    assertThatThrownBy(
            () -> trailingDisabledMapper.readValue(rawJson, RevokeStudioInviteRequest.class))
        .isInstanceOf(JacksonException.class);
  }
}
