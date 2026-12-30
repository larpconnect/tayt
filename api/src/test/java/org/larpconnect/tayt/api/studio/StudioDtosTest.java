package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

final class StudioDtosTest {
  private static final PublicStudioId SAMPLE_STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final StudioAlias SAMPLE_ALIAS = StudioAlias.parse("emerald-troupe");
  private static final Instant CREATE_TIME = Instant.parse("2026-12-28T10:00:00Z");
  private static final Instant UPDATE_TIME = Instant.parse("2026-12-28T10:05:00Z");
  private static final String SAMPLE_INVITE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final JsonMapper trailingDisabledMapper =
      JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Test
  void studioResponse_withDescription_serializesClosedOpenApiValidJsonAndLocationUri() {
    var studio =
        new StudioResponse(
            StudioResponse.canonicalName(SAMPLE_STUDIO_ID),
            SAMPLE_ALIAS,
            "Emerald Troupe",
            "Pacific Northwest parlour larps\nSecond line",
            true,
            CREATE_TIME,
            UPDATE_TIME);

    var json = jsonMapper.writeValueAsString(studio);

    assertThat(studio.locationUri())
        .isEqualTo(URI.create("/api/v1/studios/f47ac10b-58cc-4372-a567-0e02b2c3d479"));
    assertThat(json)
        .isEqualTo(
            "{\"name\":\"studios/f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"alias\":\"emerald-troupe\",\"displayName\":\"Emerald Troupe\","
                + "\"description\":\"Pacific Northwest parlour larps\\nSecond line\","
                + "\"viewerIsStudioAdmin\":true,"
                + "\"createTime\":\"2026-12-28T10:00:00Z\","
                + "\"updateTime\":\"2026-12-28T10:05:00Z\"}");
    contractValidator.assertValidResponse(
        "GET", "/api/v1/studios/emerald-troupe", 200, "application/json", json);
    contractValidator.assertValidResponse("POST", "/api/v1/studios", 201, "application/json", json);
  }

  @Test
  void studioResponse_nullDescription_omitsDescriptionFieldAndPassesOpenApi() {
    var studio =
        new StudioResponse(
            StudioResponse.canonicalName(SAMPLE_STUDIO_ID),
            SAMPLE_ALIAS,
            "Emerald Troupe",
            null,
            false,
            CREATE_TIME,
            CREATE_TIME);

    var json = jsonMapper.writeValueAsString(studio);

    assertThat(json).doesNotContain("description");
    contractValidator.assertValidResponse(
        "GET", "/api/v1/studios/" + SAMPLE_STUDIO_ID.value(), 200, "application/json", json);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "1st-guild",
        "Bad_Slug",
        "ab",
        "admin",
        "api",
        "auth",
        "healthz",
        "login",
        "logout",
        "me",
        "new",
        "pronoun-presets",
        "pronounpresets",
        "session",
        "studio-invites",
        "studio-requests",
        "studios",
        "users",
        "well-known",
        "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
        "abcdef0123456789abcdef0123456789"
      })
  void openApiStudioAliasSchema_invalidReservedOrUuidShapedAliases_reportsViolations(
      String invalidAlias) {
    var json =
        "{\"name\":\"studios/f47ac10b-58cc-4372-a567-0e02b2c3d479\","
            + "\"alias\":\""
            + invalidAlias
            + "\",\"displayName\":\"Emerald Troupe\","
            + "\"viewerIsStudioAdmin\":true,"
            + "\"createTime\":\"2026-12-28T10:00:00Z\","
            + "\"updateTime\":\"2026-12-28T10:00:00Z\"}";

    var violations =
        contractValidator.validateResponse(
            "GET", "/api/v1/studios/emerald-troupe", 200, "application/json", json);

    assertThat(violations)
        .withFailMessage("Expected OpenAPI StudioAlias rejection for '%s'", invalidAlias)
        .isNotEmpty();
  }

  @Test
  void studioResponse_invalidNameOrDisplayName_throwsIllegalArgumentException() {
    var canonicalName = StudioResponse.canonicalName(SAMPLE_STUDIO_ID);
    assertThatThrownBy(() ->
            new StudioResponse(
                "studios/01960b6a-7e20-7c10-8000-000000000010",
                SAMPLE_ALIAS,
                "Emerald",
                null,
                true,
                CREATE_TIME,
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName, SAMPLE_ALIAS, " ", null, true, CREATE_TIME, UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName, SAMPLE_ALIAS, " Emerald ", null, true, CREATE_TIME, UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName, SAMPLE_ALIAS, "a".repeat(121), null, true, CREATE_TIME, UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName, SAMPLE_ALIAS, "Bad\nName", null, true, CREATE_TIME, UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void studioResponse_invalidDescriptionOrTimestamps_throwsIllegalArgumentException() {
    var canonicalName = StudioResponse.canonicalName(SAMPLE_STUDIO_ID);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName, SAMPLE_ALIAS, "Emerald", "   ", true, CREATE_TIME, UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName,
                SAMPLE_ALIAS,
                "Emerald",
                "a".repeat(2001),
                true,
                CREATE_TIME,
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName,
                SAMPLE_ALIAS,
                "Emerald",
                "Bad\r\nLine",
                true,
                CREATE_TIME,
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioResponse(
                canonicalName, SAMPLE_ALIAS, "Emerald", null, true, UPDATE_TIME, CREATE_TIME))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void createStudioRequest_validJson_deserializesStrictlyAndRedactsInviteTokenInToString() {
    var full =
        jsonMapper.readValue(
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"description\":\"Line 1\",\"ownerEmail\":\"ops@example.org\"}",
            CreateStudioRequest.class);
    var withInvite =
        jsonMapper.readValue(
            "{\"displayName\":\"Emerald\",\"alias\":\"emerald\","
                + "\"inviteToken\":\""
                + SAMPLE_INVITE_TOKEN
                + "\"}",
            CreateStudioRequest.class);
    var minimal =
        jsonMapper.readValue(
            "{\"displayName\":\"Emerald\",\"alias\":\"emerald\"}", CreateStudioRequest.class);

    assertThat(full)
        .isEqualTo(
            new CreateStudioRequest(
                "Emerald Troupe", "emerald-troupe", "Line 1", "ops@example.org", null));
    assertThat(withInvite)
        .isEqualTo(new CreateStudioRequest("Emerald", "emerald", null, null, SAMPLE_INVITE_TOKEN));
    assertThat(minimal).isEqualTo(new CreateStudioRequest("Emerald", "emerald", null, null, null));
    assertThat(withInvite.toString())
        .contains("inviteToken=[REDACTED]")
        .doesNotContain(SAMPLE_INVITE_TOKEN);
    assertThat(minimal.toString()).contains("inviteToken=[REDACTED]");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[]",
        "\"string\"",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":\"nope\"}",
        "{\"displayName\":\"A\",\"displayName\":\"B\",\"alias\":\"abc\"}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"inviteToken\":\"a\",\"inviteToken\":\"b\"}",
        "{\"displayName\":123,\"alias\":\"abc\"}",
        "{\"displayName\":null,\"alias\":\"abc\"}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"inviteToken\":123}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"inviteToken\":null}",
        "{\"displayName\":\"A\",\"alias\":\"abc\"} {}",
        "{\"displayName\":\"A\",\"alias\":\"abc\""
      })
  void createStudioRequest_malformedOrClosedViolation_throwsJacksonException(String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, CreateStudioRequest.class))
        .isInstanceOf(JacksonException.class);
  }

  @Test
  void createStudioRequest_trailingTokensWithJacksonTrailingCheckDisabled_throwsJacksonException() {
    assertThatThrownBy(() ->
            trailingDisabledMapper.readValue(
                "{\"displayName\":\"A\",\"alias\":\"abc\"} {}", CreateStudioRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("trailing");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":123}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":null}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":true}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":{\"nested\":1}}",
        "{\"displayName\":\"A\",\"alias\":\"abc\",\"extra\":[]}"
      })
  void createStudioRequest_unknownFieldWithNonStringValue_throwsUnknownFieldException(
      String rawJson) {
    assertThatThrownBy(() -> jsonMapper.readValue(rawJson, CreateStudioRequest.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Unknown field");
  }

  @Test
  void openApiCreateStudioRequestSchema_ownerEmailAndInviteTokenMutualExclusion_enforced() {
    var ownerOnly =
        "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
            + "\"ownerEmail\":\"director@example.org\"}";
    var inviteOnly =
        "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
            + "\"inviteToken\":\""
            + SAMPLE_INVITE_TOKEN
            + "\"}";
    var combined =
        "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
            + "\"ownerEmail\":\"director@example.org\",\"inviteToken\":\""
            + SAMPLE_INVITE_TOKEN
            + "\"}";

    assertThat(TestOpenApiValidators.validateComponentSchema("CreateStudioRequest", ownerOnly))
        .isEmpty();
    assertThat(TestOpenApiValidators.validateComponentSchema("CreateStudioRequest", inviteOnly))
        .isEmpty();
    assertThat(TestOpenApiValidators.validateComponentSchema("CreateStudioRequest", combined))
        .isNotEmpty();
  }

  @Test
  void createStudioCommand_validAndInvalidInputs_acceptsNormalizedAndRejectsInvalid() {
    var ownerCommand =
        new CreateStudioCommand(
            "Emerald Troupe",
            SAMPLE_ALIAS,
            Optional.of("Parlour larps"),
            Optional.of("director@example.org"),
            Optional.empty());
    var inviteCommand =
        new CreateStudioCommand(
            "Emerald Troupe",
            SAMPLE_ALIAS,
            Optional.empty(),
            Optional.empty(),
            Optional.of(SAMPLE_INVITE_TOKEN));
    assertThat(ownerCommand.displayName()).isEqualTo("Emerald Troupe");
    assertThat(ownerCommand.ownerEmail()).contains("director@example.org");
    assertThat(ownerCommand.toString()).contains("inviteToken=[REDACTED]");
    assertThat(inviteCommand.inviteToken()).contains(SAMPLE_INVITE_TOKEN);
    assertThat(inviteCommand.toString())
        .contains("inviteToken=[REDACTED]")
        .doesNotContain(SAMPLE_INVITE_TOKEN);
  }

  @Test
  void createStudioCommand_invalidEmailTokenOrCombined_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.of("UPPER@example.org"),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.of(" director@example.org "),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.of("dir\u00A0ector@example.org"),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.of("invalid-email"),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void createStudioCommand_invalidInviteTokenOrCombinedWithOwnerEmail_throwsIllegalArgument() {
    assertThat(StudioValidationSupport.isCanonicalRawInviteToken(SAMPLE_INVITE_TOKEN)).isTrue();
    assertThat(
            StudioValidationSupport.isCanonicalRawInviteToken(
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
        .isTrue();
    assertThat(
            StudioValidationSupport.isCanonicalRawInviteToken(
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"))
        .isFalse();
    assertThat(
            StudioValidationSupport.isCanonicalRawInviteToken(
                "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdF"))
        .isFalse();
    assertThat(StudioValidationSupport.isCanonicalRawInviteToken("too-short")).isFalse();

    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.empty(),
                Optional.of("too-short")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.empty(),
                Optional.of("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new CreateStudioCommand(
                "Emerald",
                SAMPLE_ALIAS,
                Optional.empty(),
                Optional.of("director@example.org"),
                Optional.of(SAMPLE_INVITE_TOKEN)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not both be specified");
  }

  @Test
  void studioPageRequestAndListStudiosResponse_validAndInvalidBounds_validateOpenApiContract() {
    var pageRequest = new StudioPageRequest(true, 20, Optional.of("cursor-token-1"));
    assertThat(pageRequest.mineOnly()).isTrue();
    assertThat(pageRequest.pageSize()).isEqualTo(20);
    assertThat(pageRequest.pageToken()).contains("cursor-token-1");

    assertThatThrownBy(() -> new StudioPageRequest(false, 0, Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StudioPageRequest(false, 101, Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StudioPageRequest(false, 20, Optional.of("")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StudioPageRequest(false, 20, Optional.of("bad token")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StudioPageRequest(false, 20, Optional.of("bad\u00A0token")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StudioPageRequest(false, 20, Optional.of("a".repeat(257))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new StudioPageRequest(false, 20, Optional.of("bad\ntoken")))
        .isInstanceOf(IllegalArgumentException.class);

    var studio =
        new StudioResponse(
            StudioResponse.canonicalName(SAMPLE_STUDIO_ID),
            SAMPLE_ALIAS,
            "Emerald Troupe",
            null,
            true,
            CREATE_TIME,
            CREATE_TIME);
    var response = new ListStudiosResponse(ImmutableList.of(studio), "");
    var json = jsonMapper.writeValueAsString(response);
    contractValidator.assertValidResponse("GET", "/api/v1/studios", 200, "application/json", json);

    var tooMany =
        IntStream.range(0, 101)
            .mapToObj(ignored -> studio)
            .collect(ImmutableList.toImmutableList());
    assertThatThrownBy(() -> new ListStudiosResponse(tooMany, ""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListStudiosResponse(ImmutableList.of(), "a".repeat(257)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListStudiosResponse(ImmutableList.of(), "bad\ntoken"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void resultRecordsAndSafeInstance_validAndInvalidInputs_validateProblemDetailAndCanonicalPaths() {
    assertThat(StudioValidationSupport.safeStudioInstance(SAMPLE_STUDIO_ID.value().toString()))
        .isEqualTo(URI.create("/api/v1/studios/" + SAMPLE_STUDIO_ID.value()));
    assertThat(StudioValidationSupport.safeStudioInstance("emerald-troupe"))
        .isEqualTo(URI.create("/api/v1/studios/emerald-troupe"));
    assertThat(StudioValidationSupport.safeStudioInstance("1st-bad"))
        .isEqualTo(URI.create("/api/v1/studios"));

    assertThatThrownBy(() -> new CreateStudioResult.BadRequest(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioResult.Unauthorized("a".repeat(1025), false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioResult.Forbidden("Bad\nDetail"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioResult.NotFound(""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CreateStudioResult.Conflict("Bad\rDetail"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListStudiosResult.BadRequest(" "))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ListStudiosResult.Unauthorized(" ", true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new GetStudioResult.Unauthorized(" ", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new GetStudioResult.NotFound(" "))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
