package org.larpconnect.tayt.test.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class OpenApiHeaderValidatorTest {
  private static final String HEADER_SPEC =
      """
      {
        "openapi": "3.1.0",
        "jsonSchemaDialect": "https://spec.openapis.org/oas/3.1/dialect/base",
        "info": { "title": "Header Test", "version": "0.1.0" },
        "paths": {
          "/redirect": {
            "get": {
              "responses": {
                "302": {
                  "description": "Redirect",
                  "headers": {
                    "Location": {
                      "required": true,
                      "schema": { "type": "string", "format": "uri" }
                    },
                    "Cache-Control": {
                      "$ref": "#/components/headers/NoStore"
                    },
                    "Set-Cookie": {
                      "required": true,
                      "schema": { "type": "string" }
                    },
                    "X-Optional": {
                      "required": false,
                      "schema": { "type": "string" }
                    },
                    "X-Free-Form": {
                      "required": false
                    }
                  }
                }
              }
            }
          },
          "/logout": {
            "post": {
              "responses": {
                "204": {
                  "description": "No content",
                  "headers": {
                    "Cache-Control": {
                      "$ref": "#/components/headers/NoStore"
                    },
                    "X-Trace-Id": {
                      "required": false,
                      "schema": { "$ref": "#/components/schemas/TraceId" }
                    }
                  }
                }
              }
            }
          },
          "/typed": {
            "get": {
              "responses": {
                "503": {
                  "description": "Service Unavailable",
                  "headers": {
                    "Retry-After": {
                      "required": true,
                      "schema": { "$ref": "#/components/schemas/NonNegativeSeconds" }
                    },
                    "X-Retry-Flexible": {
                      "required": false,
                      "schema": {
                        "oneOf": [
                          { "$ref": "#/components/schemas/NonNegativeSeconds" },
                          { "type": "string", "pattern": "^[A-Z][a-z]{2}, .+$" }
                        ]
                      }
                    },
                    "X-Union-Header": {
                      "required": false,
                      "schema": { "type": ["integer", "string"] }
                    },
                    "X-Score": {
                      "required": false,
                      "schema": { "type": "number", "minimum": 0, "maximum": 1 }
                    },
                    "X-Cached": {
                      "required": false,
                      "schema": { "type": "boolean" }
                    },
                    "X-String-Literal": {
                      "required": false,
                      "schema": { "type": "string" }
                    }
                  }
                }
              }
            }
          }
        },
        "components": {
          "headers": {
            "NoStore": {
              "required": true,
              "schema": { "type": "string", "pattern": "(^|,\\\\s*)no-store(\\\\s*,|$)" }
            }
          },
          "schemas": {
            "NonNegativeSeconds": {
              "type": "integer",
              "minimum": 0
            },
            "TraceId": {
              "type": "string",
              "pattern": "^[0-9a-f]{32}$",
              "not": { "const": "00000000000000000000000000000000" }
            }
          }
        }
      }
      """;

  private final OpenApiContractValidator headerValidator =
      OpenApiContractValidator.fromJson(HEADER_SPEC);

  @Test
  void validateResponse_headerOnly302And204WithValidHeaders_returnsNoViolations() {
    var redirectHeaders =
        Map.of(
            "location", List.of("https://accounts.google.com/o/oauth2/v2/auth"),
            "cache-control", List.of("no-store"),
            "Set-Cookie", List.of("tayt_oauth_state=abc; HttpOnly"));
    var logoutHeaders = Map.of("Cache-Control", List.of("private, no-store"));

    headerValidator.assertValidResponse("GET", "/redirect", 302, null, "", redirectHeaders);
    headerValidator.assertValidResponse("POST", "/logout", 204, null, "", logoutHeaders);
  }

  @Test
  void validateResponse_headerOnlyWithNonEmptyBody_reportsViolation() {
    var headers = Map.of("Cache-Control", List.of("no-store"));

    var violations =
        headerValidator.validateResponse("POST", "/logout", 204, null, "unexpected", headers);

    assertThat(violations).singleElement().asString().contains("must have an empty body");
  }

  @Test
  void validateResponse_missingRequiredOrInvalidHeaders_reportsAllViolations() {
    var headers =
        Map.of(
            "Location", List.of("/relative-not-absolute-uri"),
            "Cache-Control", List.of("max-age=60"));

    var violations = headerValidator.validateResponse("GET", "/redirect", 302, null, "", headers);

    assertThat(violations)
        .anyMatch(v -> v.contains("expected an absolute URI"))
        .anyMatch(v -> v.contains("Cache-Control"))
        .anyMatch(v -> v.contains("Missing required response header 'Set-Cookie'"));
  }

  @Test
  void validateResponse_invalidUriSyntaxAndOptionalHeaderAndNoSchemaHeader_behavesCorrectly() {
    var headers =
        Map.of(
            "Location", List.of("http://bad uri with spaces"),
            "Cache-Control", List.of("no-store"),
            "Set-Cookie", List.of("a=b"),
            "X-Free-Form", List.of("anything"));

    var violations = headerValidator.validateResponse("GET", "/redirect", 302, null, "", headers);

    assertThat(violations).singleElement().asString().contains("expected an absolute URI");
  }

  @Test
  void validateResponse_nonStringHeaderSchemasWithValidValues_returnsNoViolations() {
    var headers =
        Map.of(
            "Retry-After", List.of("120", "0"),
            "X-Retry-Flexible", List.of("30", "Sat, 26 Dec 2026 06:00:00 GMT"),
            "X-Union-Header", List.of("42", "fallback-token"),
            "X-Score", List.of("0.75", "1", "5e-1"),
            "X-Cached", List.of("true", "false"),
            "X-String-Literal", List.of("120", "true", "0.75"));

    headerValidator.assertValidResponse("GET", "/typed", 503, null, "", headers);
  }

  @Test
  void validateResponse_nonStringHeaderSchemasWithInvalidValues_reportsViolations() {
    var headers =
        Map.of(
            "Retry-After", List.of("-5", "12.5", "soon", "", "+5"),
            "X-Score", List.of("1.5", "not-a-number", "", "+0.5"),
            "X-Cached", List.of("yes"));

    var violations = headerValidator.validateResponse("GET", "/typed", 503, null, "", headers);

    assertThat(violations)
        .hasSize(10)
        .anyMatch(v -> v.contains("Retry-After") && v.contains("minimum"))
        .anyMatch(v -> v.contains("Retry-After") && v.contains("integer"))
        .anyMatch(v -> v.contains("X-Score") && v.contains("maximum"))
        .anyMatch(v -> v.contains("X-Score") && v.contains("number"))
        .anyMatch(v -> v.contains("X-Cached") && v.contains("boolean"));
  }

  @Test
  void validateResponse_caseInsensitiveDuplicateHeaderEntries_validatesAllValues() {
    var headers = new LinkedHashMap<String, List<String>>();
    headers.put("Cache-Control", List.of("no-store"));
    headers.put("cache-control", List.of("max-age=60"));

    var violations = headerValidator.validateResponse("POST", "/logout", 204, null, "", headers);

    assertThat(violations).singleElement().asString().contains("Cache-Control");
  }

  @Test
  void headerMap_mutableHeaderValueLists_copiesIntoDeeplyImmutableMap() {
    var mutableCookies = new ArrayList<>(List.of("a=1", "b=2"));
    var entries =
        List.<Map.Entry<String, List<String>>>of(
            Map.entry("Cache-Control", List.of("no-store")),
            Map.entry("Set-Cookie", mutableCookies));

    var copied = OpenApiContractValidator.headerMap(entries);
    mutableCookies.add("mutated=3");

    assertThat(copied)
        .isEqualTo(
            ImmutableMap.of(
                "Cache-Control", ImmutableList.of("no-store"),
                "Set-Cookie", ImmutableList.of("a=1", "b=2")));
    assertThat(OpenApiContractValidator.headerMap(List.of())).isEmpty();
    headerValidator.assertValidResponse("POST", "/logout", 204, null, "", copied);
  }

  @Test
  void headerMap_duplicateExactKeys_throwsIllegalArgumentException() {
    var duplicateEntries =
        List.<Map.Entry<String, List<String>>>of(
            Map.entry("Cache-Control", List.of("no-store")),
            Map.entry("Cache-Control", List.of("private")));

    assertThatThrownBy(() -> OpenApiContractValidator.headerMap(duplicateEntries))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void fromJson_nonLocalOrBrokenHeaderRef_throwsIllegalStateException() {
    var nonLocalSpec =
        """
        {
          "openapi": "3.1.0",
          "info": { "title": "Bad Header Ref", "version": "0.1.0" },
          "paths": {
            "/h": {
              "get": {
                "responses": {
                  "204": {
                    "description": "No Content",
                    "headers": {
                      "Cache-Control": { "$ref": "https://example.invalid/hdr.json" }
                    }
                  }
                }
              }
            }
          }
        }
        """;
    var brokenSpec =
        """
        {
          "openapi": "3.1.0",
          "info": { "title": "Broken Header Ref", "version": "0.1.0" },
          "paths": {
            "/h": {
              "get": {
                "responses": {
                  "204": {
                    "description": "No Content",
                    "headers": {
                      "Cache-Control": { "$ref": "#/components/headers/Missing" }
                    }
                  }
                }
              }
            }
          }
        }
        """;

    assertThatThrownBy(() -> OpenApiContractValidator.fromJson(nonLocalSpec))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("non-local header");
    assertThatThrownBy(() -> OpenApiContractValidator.fromJson(brokenSpec))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Broken local header");
  }

  @Test
  void assertValidResponse_withHeadersAndViolations_throwsAssertionError() {
    assertThatThrownBy(
            () -> headerValidator.assertValidResponse("POST", "/logout", 204, null, "", Map.of()))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("Cache-Control");
  }

  @Test
  void validateResponse_xTraceIdValidLowercaseHexOrOmitted_returnsNoViolations() {
    var omitted = Map.of("Cache-Control", List.of("no-store"));
    var validLowercase =
        Map.of(
            "Cache-Control", List.of("no-store"),
            "X-Trace-Id", List.of("4bf92f3577b34da6a3ce929d0e0e4736"));
    var validCaseInsensitiveHeaderName =
        Map.of(
            "Cache-Control", List.of("no-store"),
            "x-trace-id", List.of("0123456789abcdef0123456789abcdef"));

    headerValidator.assertValidResponse("POST", "/logout", 204, null, "", omitted);
    headerValidator.assertValidResponse("POST", "/logout", 204, null, "", validLowercase);
    headerValidator.assertValidResponse(
        "POST", "/logout", 204, null, "", validCaseInsensitiveHeaderName);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "4BF92F3577B34DA6A3CE929D0E0E4736",
        "4bf92f3577b34da6a3ce929d0e0e473A",
        "",
        "4bf92f3577b34da6a3ce929d0e0e473",
        "4bf92f3577b34da6a3ce929d0e0e47360",
        "4bf92f3577b34da6a3ce929d0e0e473g",
        "4bf92f35-77b3-4da6-a3ce-929d0e0e"
      })
  void validateResponse_xTraceIdMalformed_reportsPatternViolation(String invalidTraceId) {
    var headers =
        Map.of(
            "Cache-Control", List.of("no-store"),
            "X-Trace-Id", List.of(invalidTraceId));

    var violations = headerValidator.validateResponse("POST", "/logout", 204, null, "", headers);

    assertThat(violations).singleElement().asString().contains("X-Trace-Id").contains("pattern");
  }

  @Test
  void validateResponse_xTraceIdAllZeros_reportsNotViolation() {
    var headers =
        Map.of(
            "Cache-Control", List.of("no-store"),
            "X-Trace-Id", List.of("00000000000000000000000000000000"));

    var violations = headerValidator.validateResponse("POST", "/logout", 204, null, "", headers);

    assertThat(violations).singleElement().asString().contains("X-Trace-Id").contains("not");
  }
}
