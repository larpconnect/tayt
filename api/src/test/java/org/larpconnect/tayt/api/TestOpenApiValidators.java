package org.larpconnect.tayt.api;

import com.google.common.collect.ImmutableList;
import com.google.common.io.Resources;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Shared immutable {@link OpenApiContractValidator} instance reused across {@code :api} tests. */
public final class TestOpenApiValidators {
  private static final String SCHEMA_ROUTE_PREFIX = "/components/schemas/";
  private static final OpenApiContractValidator defaultValidator =
      OpenApiContractValidator.fromDefaultClasspath();
  private static final OpenApiContractValidator componentSchemaValidator =
      buildComponentSchemaValidator();

  private TestOpenApiValidators() {}

  /** Returns the shared validator loaded from {@code openapi/openapi.json}. */
  public static OpenApiContractValidator defaultValidator() {
    return defaultValidator;
  }

  /**
   * Validates a JSON payload directly against a named schema under {@code components.schemas} in
   * {@code openapi/openapi.json} using the OpenAPI 3.1 / JSON Schema Draft 2020-12 engine.
   */
  public static ImmutableList<String> validateComponentSchema(String schemaName, String jsonBody) {
    return componentSchemaValidator.validateResponse(
        "GET", SCHEMA_ROUTE_PREFIX + schemaName, 200, "application/json", jsonBody);
  }

  private static OpenApiContractValidator buildComponentSchemaValidator() {
    var mapper = JsonMapper.builder().build();
    var rawSpec = readDefaultSpec();
    var specRoot = mapper.readTree(rawSpec);
    var components = specRoot.path("components");
    var schemas = components.path("schemas");
    var syntheticRoot = mapper.createObjectNode();
    syntheticRoot.put("openapi", "3.1.0");
    syntheticRoot.put("jsonSchemaDialect", "https://spec.openapis.org/oas/3.1/dialect/base");
    var paths = syntheticRoot.putObject("paths");
    for (var schemaName : schemas.propertyNames()) {
      addSchemaRoute(paths, schemaName);
    }
    syntheticRoot.set("components", components);
    return OpenApiContractValidator.fromJson(mapper.writeValueAsString(syntheticRoot));
  }

  private static void addSchemaRoute(ObjectNode paths, String schemaName) {
    paths
        .putObject(SCHEMA_ROUTE_PREFIX + schemaName)
        .putObject("get")
        .putObject("responses")
        .putObject("200")
        .putObject("content")
        .putObject("application/json")
        .putObject("schema")
        .put("$ref", "#/components/schemas/" + schemaName);
  }

  private static String readDefaultSpec() {
    try {
      return Resources.toString(
          Resources.getResource(OpenApiContractValidator.DEFAULT_SPEC_RESOURCE),
          StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to read OpenAPI specification", ex);
    }
  }
}
