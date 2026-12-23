package org.larpconnect.tayt.test.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

final class OpenApiContractValidatorTest {
  private static final String HEALTH_SPEC =
      """
      {
        "openapi": "3.1.0",
        "jsonSchemaDialect": "https://spec.openapis.org/oas/3.1/dialect/base",
        "info": { "title": "Health Test", "version": "0.1.0" },
        "paths": {
          "/healthz": {
            "summary": "Health endpoint",
            "get": {
              "responses": {
                "200": {
                  "description": "OK",
                  "content": {
                    "application/json": {
                      "schema": {
                        "type": "object",
                        "additionalProperties": false,
                        "required": ["status"],
                        "properties": { "status": { "type": "string", "const": "UP" } }
                      }
                    }
                  }
                },
                "500": {
                  "description": "Unhealthy",
                  "content": {
                    "application/json": {
                      "schema": {
                        "type": "object",
                        "additionalProperties": false,
                        "required": ["status"],
                        "properties": { "status": { "type": "string", "const": "DOWN" } }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
      """;

  private final OpenApiContractValidator validator = OpenApiContractValidator.fromJson(HEALTH_SPEC);

  @Test
  void format_routeWithMethodAndPath_returnsSpaceDelimitedLabel() {
    var route = new OpenApiRoute("GET", "/healthz");

    assertThat(route.format()).isEqualTo("GET /healthz");
  }

  @Test
  void equals_acrossValueEqualityBranches_matchesMethodAndPath() {
    var route = new OpenApiRoute("GET", "/healthz");
    var sameReference = route;
    var equalCopy = new OpenApiRoute("GET", "/healthz");
    var differentMethod = new OpenApiRoute("POST", "/healthz");
    var differentPath = new OpenApiRoute("GET", "/readyz");

    assertThat(route)
        .isEqualTo(sameReference)
        .isEqualTo(equalCopy)
        .hasSameHashCodeAs(equalCopy)
        .isNotEqualTo(differentMethod)
        .isNotEqualTo(differentPath)
        .isNotEqualTo(null)
        .isNotEqualTo("GET /healthz");
    assertThat(route.toString()).contains("GET").contains("/healthz");
  }

  @Test
  void fromClasspath_leadingSlashAndRelativePath_loadsOpenApiSpec() {
    var relative = OpenApiContractValidator.fromClasspath("openapi/test-openapi.json");
    var withSlash = OpenApiContractValidator.fromClasspath("/openapi/test-openapi.json");

    assertThat(relative.declaredRoutes()).containsExactly(new OpenApiRoute("GET", "/ping"));
    assertThat(withSlash.declaredRoutes()).containsExactly(new OpenApiRoute("GET", "/ping"));
  }

  @Test
  void fromClasspath_missingResource_throwsIllegalStateException() {
    assertThatThrownBy(() -> OpenApiContractValidator.fromClasspath("openapi/does-not-exist.json"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("not found");
  }

  @Test
  void fromDefaultClasspath_missingDefaultSpecInTestModule_throwsIllegalStateException() {
    assertThatThrownBy(OpenApiContractValidator::fromDefaultClasspath)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(OpenApiContractValidator.DEFAULT_SPEC_RESOURCE);
  }

  @Test
  void validateResponse_valid200And500Responses_returnsNoViolations() {
    validator.assertValidResponse(
        "GET", "/healthz", 200, "application/json", "{\"status\":\"UP\"}");
    validator.assertValidResponse(
        "GET", "/healthz", 200, "application/json; charset=UTF-8", "{\"status\":\"UP\"}");
    validator.assertValidResponse(
        "GET", "/healthz?probe=1", 500, "application/json", "{\"status\":\"DOWN\"}");
  }

  @Test
  void validateResponse_componentSchemaRef_resolvesAndEnforcesSchema() {
    var spec =
        """
        {
          "openapi": "3.1.0",
          "jsonSchemaDialect": "https://spec.openapis.org/oas/3.1/dialect/base",
          "info": { "title": "Ref Test", "version": "0.1.0" },
          "paths": {
            "/healthz": {
              "get": {
                "responses": {
                  "200": {
                    "description": "OK",
                    "content": {
                      "application/json": {
                        "schema": { "$ref": "#/components/schemas/HealthUp" }
                      }
                    }
                  }
                }
              }
            }
          },
          "components": {
            "schemas": {
              "HealthUp": {
                "type": "object",
                "additionalProperties": false,
                "required": ["status"],
                "properties": { "status": { "type": "string", "const": "UP" } }
              }
            }
          }
        }
        """;
    var refValidator = OpenApiContractValidator.fromJson(spec);

    refValidator.assertValidResponse(
        "GET", "/healthz", 200, "application/json", "{\"status\":\"UP\"}");
    assertThat(
            refValidator.validateResponse(
                "GET", "/healthz", 200, "application/json", "{\"status\":\"UP\",\"extra\":true}"))
        .isNotEmpty();
  }

  @Test
  void validateResponse_localResponseRefWithEscapedPointer_resolvesSchema() {
    var spec =
        """
        {
          "openapi": "3.1.0",
          "jsonSchemaDialect": "https://spec.openapis.org/oas/3.1/dialect/base",
          "info": { "title": "Response Ref Test", "version": "0.1.0" },
          "paths": {
            "/healthz": {
              "get": {
                "responses": {
                  "200": { "$ref": "#/components/responses/Ok~1Health~0Check" }
                }
              }
            }
          },
          "components": {
            "responses": {
              "Ok/Health~Check": {
                "description": "OK",
                "content": {
                  "application/json": {
                    "schema": {
                      "type": "object",
                      "additionalProperties": false,
                      "required": ["status"],
                      "properties": { "status": { "type": "string", "const": "UP" } }
                    }
                  }
                }
              }
            }
          }
        }
        """;
    var refValidator = OpenApiContractValidator.fromJson(spec);

    refValidator.assertValidResponse(
        "GET", "/healthz", 200, "application/json", "{\"status\":\"UP\"}");
    assertThat(
            refValidator.validateResponse(
                "GET", "/healthz", 200, "application/json", "{\"status\":\"DOWN\"}"))
        .isNotEmpty();
  }

  @Test
  void fromJson_nonLocalResponseRef_throwsIllegalStateException() {
    var spec =
        """
        {
          "openapi": "3.1.0",
          "info": { "title": "External Ref", "version": "0.1.0" },
          "paths": {
            "/healthz": {
              "get": {
                "responses": {
                  "200": { "$ref": "https://example.invalid/responses/ok.json" }
                }
              }
            }
          }
        }
        """;

    assertThatThrownBy(() -> OpenApiContractValidator.fromJson(spec))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("non-local");
  }

  @Test
  void fromJson_brokenLocalResponseRef_throwsIllegalStateException() {
    var spec =
        """
        {
          "openapi": "3.1.0",
          "info": { "title": "Broken Ref", "version": "0.1.0" },
          "paths": {
            "/healthz": {
              "get": {
                "responses": {
                  "200": { "$ref": "#/components/responses/Missing" }
                }
              }
            }
          }
        }
        """;

    assertThatThrownBy(() -> OpenApiContractValidator.fromJson(spec))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Broken local");
  }

  @Test
  void validateResponse_responseWithoutContentSchema_reportsViolation() {
    var spec =
        """
        {
          "openapi": "3.1.0",
          "info": { "title": "No Schema", "version": "0.1.0" },
          "paths": {
            "/empty": {
              "get": {
                "responses": {
                  "200": {
                    "description": "No schema",
                    "content": { "application/json": {} }
                  }
                }
              }
            }
          }
        }
        """;
    var emptyValidator = OpenApiContractValidator.fromJson(spec);

    var violations =
        emptyValidator.validateResponse("GET", "/empty", 200, "application/json", "{}");

    assertThat(violations).singleElement().asString().contains("No response content schemas");
  }

  @Test
  void validateResponse_undeclaredRoute_reportsViolation() {
    var violations =
        validator.validateResponse(
            "GET", "/unknown", 200, "application/json", "{\"status\":\"UP\"}");

    assertThat(violations).singleElement().asString().contains("Undocumented route");
  }

  @Test
  void validateResponse_undeclaredStatusCode_reportsViolation() {
    var violations =
        validator.validateResponse(
            "GET", "/healthz", 503, "application/json", "{\"status\":\"DOWN\"}");

    assertThat(violations).singleElement().asString().contains("Undeclared status 503");
  }

  @Test
  void validateResponse_extraPropertyOnClosedSchema_reportsViolation() {
    var violations =
        validator.validateResponse(
            "GET", "/healthz", 200, "application/json", "{\"status\":\"UP\",\"extra\":true}");

    assertThat(violations).isNotEmpty();
  }

  @Test
  void validateResponse_unexpectedContentType_reportsViolation() {
    var violations =
        validator.validateResponse("GET", "/healthz", 200, "text/html", "{\"status\":\"UP\"}");

    assertThat(violations).singleElement().asString().contains("Unexpected Content-Type");
  }

  @Test
  void validateResponse_invalidContentType_reportsViolation() {
    var violations =
        validator.validateResponse("GET", "/healthz", 200, null, "{\"status\":\"UP\"}");

    assertThat(violations).singleElement().asString().contains("Invalid or missing Content-Type");
  }

  @Test
  void validateResponse_blankJsonBody_reportsViolation() {
    var violations = validator.validateResponse("GET", "/healthz", 200, "application/json", "   ");

    assertThat(violations).singleElement().asString().contains("must not be blank");
  }

  @Test
  void validateResponse_malformedJsonBody_reportsViolation() {
    var violations =
        validator.validateResponse("GET", "/healthz", 200, "application/json", "{invalid");

    assertThat(violations).singleElement().asString().contains("not valid JSON");
  }

  @Test
  void validateResponse_duplicateJsonKey_reportsViolation() {
    var violations =
        validator.validateResponse(
            "GET", "/healthz", 200, "application/json", "{\"status\":\"DOWN\",\"status\":\"UP\"}");

    assertThat(violations).singleElement().asString().contains("not valid JSON");
  }

  @Test
  void assertValidResponse_mismatchPayload_throwsAssertionError() {
    assertThatThrownBy(() ->
            validator.assertValidResponse(
                "GET", "/healthz", 200, "application/json", "{\"status\":\"DOWN\"}"))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("OpenAPI contract violation");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"application/json", "APPLICATION/JSON", "application/json; charset=UTF-8"})
  void normalizeMediaType_validTypes_returnsLowercaseBaseType(String header) {
    assertThat(OpenApiContractValidator.normalizeMediaType(header)).contains("application/json");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "   ",
        "not a media type",
        "*/*",
        "application/*",
        "application/json; charset=utf-8; charset=iso-8859-1"
      })
  void normalizeMediaType_invalidWildcardOrDuplicateParameter_returnsEmpty(String header) {
    assertThat(OpenApiContractValidator.normalizeMediaType(header)).isEmpty();
  }

  @Test
  void extractJsonStringField_validObjectField_returnsValue() {
    assertThat(OpenApiContractValidator.extractJsonStringField("{\"status\":\"UP\"}", "status"))
        .contains("UP");
  }

  @ParameterizedTest
  @ValueSource(strings = {"[]", "{\"status\":42}", "{}", "{bad-json"})
  void extractJsonStringField_nonObjectMissingNonStringOrMalformed_returnsEmpty(String body) {
    assertThat(OpenApiContractValidator.extractJsonStringField(body, "status")).isEmpty();
  }

  @Test
  void assertExclusiveStringField_closedObjectMatchingExpected_succeeds() {
    OpenApiContractValidator.assertExclusiveStringField("{\"status\":\"UP\"}", "status", "UP");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[]",
        "{\"status\":\"UP\",\"extra\":true}",
        "{\"other\":\"UP\"}",
        "{\"status\":200}",
        "{\"status\":\"DOWN\"}",
        "not-json"
      })
  void assertExclusiveStringField_invalidPayloads_throwsAssertionError(String body) {
    assertThatThrownBy(
            () -> OpenApiContractValidator.assertExclusiveStringField(body, "status", "UP"))
        .isInstanceOf(AssertionError.class);
  }
}
