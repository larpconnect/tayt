package org.larpconnect.tayt.test.openapi;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.net.MediaType;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.dialect.Dialects;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiHeaderValidator.HeaderRule;
import org.larpconnect.tayt.test.openapi.OpenApiHeaderValidator.ResolvedNode;
import org.larpconnect.tayt.test.openapi.OpenApiPathMatcher.MatchResult;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Validates HTTP responses against an OpenAPI 3.1 JSON specification using Draft 2020-12. */
public final class OpenApiContractValidator {
  /** Default classpath resource path for Tayt's canonical OpenAPI 3.1 contract. */
  public static final String DEFAULT_SPEC_RESOURCE = "openapi/openapi.json";

  private static final String SPEC_BASE_IRI = "https://tayt.local/openapi/openapi.json";
  private static final ImmutableSet<String> HTTP_METHODS =
      ImmutableSet.of("get", "put", "post", "delete", "options", "head", "patch", "trace", "query");
  private static final JsonMapper jsonMapper = createJsonMapper();

  private final ImmutableSet<OpenApiRoute> declaredRoutes;
  private final ImmutableMap<OpenApiRoute, ImmutableSet<String>> declaredStatusCodes;
  private final ImmutableMap<ResponseKey, ResponseSpec> responseSpecs;
  private final OpenApiPathMatcher pathMatcher;

  private OpenApiContractValidator(
      ImmutableSet<OpenApiRoute> declaredRoutes,
      ImmutableMap<OpenApiRoute, ImmutableSet<String>> declaredStatusCodes,
      ImmutableMap<ResponseKey, ResponseSpec> responseSpecs,
      OpenApiPathMatcher pathMatcher) {
    this.declaredRoutes = declaredRoutes;
    this.declaredStatusCodes = declaredStatusCodes;
    this.responseSpecs = responseSpecs;
    this.pathMatcher = pathMatcher;
  }

  /** Loads the validator using {@link #DEFAULT_SPEC_RESOURCE} from the classpath. */
  public static OpenApiContractValidator fromDefaultClasspath() {
    return fromClasspath(DEFAULT_SPEC_RESOURCE);
  }

  /** Loads the validator from a classpath resource path (with or without a leading slash). */
  public static OpenApiContractValidator fromClasspath(String resourcePath) {
    var rawJson = readClasspathResource(resourcePath);
    return fromJson(rawJson);
  }

  /** Builds a validator from raw OpenAPI 3.1 JSON text. */
  public static OpenApiContractValidator fromJson(String rawOpenApiJson) {
    var root = jsonMapper.readTree(rawOpenApiJson);
    var schemaRegistry = createSchemaRegistry(rawOpenApiJson);
    var parsedSpec = parseSpec(root, schemaRegistry);
    var pathMatcher = OpenApiPathMatcher.compile(parsedSpec.routes());
    return create(parsedSpec, pathMatcher);
  }

  /** Returns all routes declared under {@code paths} in the loaded OpenAPI specification. */
  public ImmutableSet<OpenApiRoute> declaredRoutes() {
    return declaredRoutes;
  }

  /**
   * Validates an HTTP response status, media type, and body against the loaded specification and
   * returns any violation messages.
   */
  public ImmutableList<String> validateResponse(
      String method, String path, int statusCode, @Nullable String contentType, String body) {
    return validateResponseInternal(method, path, statusCode, contentType, body, null);
  }

  /**
   * Validates an HTTP response status, media type, body, and declared response headers against the
   * loaded specification and returns any violation messages.
   */
  public ImmutableList<String> validateResponse(
      String method,
      String path,
      int statusCode,
      @Nullable String contentType,
      String body,
      Map<String, ? extends Collection<String>> responseHeaders) {
    return validateResponseInternal(method, path, statusCode, contentType, body, responseHeaders);
  }

  /** Asserts that an HTTP response conforms strictly to the loaded OpenAPI 3.1 specification. */
  public void assertValidResponse(
      String method, String path, int statusCode, @Nullable String contentType, String body) {
    var violations = validateResponse(method, path, statusCode, contentType, body);
    assertNoViolations(method, path, statusCode, violations);
  }

  /**
   * Asserts that an HTTP response body and declared response headers conform strictly to the loaded
   * OpenAPI 3.1 specification.
   */
  public void assertValidResponse(
      String method,
      String path,
      int statusCode,
      @Nullable String contentType,
      String body,
      Map<String, ? extends Collection<String>> responseHeaders) {
    var violations = validateResponse(method, path, statusCode, contentType, body, responseHeaders);
    assertNoViolations(method, path, statusCode, violations);
  }

  /**
   * Copies an iterable of HTTP header entries (such as Spring's {@code HttpHeaders.headerSet()})
   * into an immutable map of header names to immutable value lists.
   */
  public static ImmutableMap<String, ImmutableList<String>> headerMap(
      Iterable<Map.Entry<String, List<String>>> entries) {
    return StreamSupport.stream(entries.spliterator(), false)
        .collect(
            toImmutableMap(Map.Entry::getKey, entry -> ImmutableList.copyOf(entry.getValue())));
  }

  /**
   * Parses and normalizes a media type header, rejecting wildcards and duplicate parameters.
   *
   * @return lowercase {@code type/subtype}, or empty when absent, malformed, or disallowed
   */
  public static Optional<String> normalizeMediaType(@Nullable String contentType) {
    if (contentType == null || contentType.isBlank()) {
      return Optional.empty();
    }
    try {
      var parsed = MediaType.parse(contentType);
      if (parsed.hasWildcard() || hasDuplicateParameters(parsed)) {
        return Optional.empty();
      }
      return Optional.of((parsed.type() + "/" + parsed.subtype()).toLowerCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  /**
   * Extracts a top-level string field from a JSON object payload using strict duplicate detection.
   *
   * @return field value when {@code body} is a valid JSON object with a string {@code fieldName}
   */
  public static Optional<String> extractJsonStringField(String body, String fieldName) {
    try {
      var node = jsonMapper.readTree(body);
      var fieldNode = node.path(fieldName);
      if (!node.isObject() || !fieldNode.isString()) {
        return Optional.empty();
      }
      return Optional.of(fieldNode.asString());
    } catch (JacksonException ex) {
      return Optional.empty();
    }
  }

  /**
   * Asserts that {@code body} is a closed JSON object containing only {@code fieldName} set to
   * {@code expectedValue}.
   */
  public static void assertExclusiveStringField(
      String body, String fieldName, String expectedValue) {
    var payloadNode = parseStrictJsonObject(body);
    assertThat(payloadNode.isObject())
        .withFailMessage("Expected JSON object response body but got: %s", body)
        .isTrue();
    assertThat(payloadNode.size() == 1 && payloadNode.has(fieldName))
        .withFailMessage(
            "Expected closed JSON object containing only '%s' field, got: %s", fieldName, body)
        .isTrue();
    var fieldNode = payloadNode.path(fieldName);
    assertThat(fieldNode.isString())
        .withFailMessage("Expected string '%s' field in response body: %s", fieldName, body)
        .isTrue();
    assertThat(fieldNode.asString()).isEqualTo(expectedValue);
  }

  private ImmutableList<String> validateResponseInternal(
      String method,
      String path,
      int statusCode,
      @Nullable String contentType,
      String body,
      @Nullable Map<String, ? extends Collection<String>> responseHeaders) {
    var requestedRoute = new OpenApiRoute(method.toUpperCase(Locale.ROOT), stripQuery(path));
    return switch (pathMatcher.resolve(requestedRoute)) {
      case MatchResult.Exact(var route) ->
          validateMatchedRoute(route, statusCode, contentType, body, responseHeaders);
      case MatchResult.Matched(var route) ->
          validateMatchedRoute(route, statusCode, contentType, body, responseHeaders);
      case MatchResult.Unmatched() ->
          ImmutableList.of("Undocumented route: " + requestedRoute.format());
      case MatchResult.Ambiguous(var candidates) ->
          ImmutableList.of(formatAmbiguousRouteViolation(requestedRoute, candidates));
    };
  }

  private ImmutableList<String> validateMatchedRoute(
      OpenApiRoute route,
      int statusCode,
      @Nullable String contentType,
      String body,
      @Nullable Map<String, ? extends Collection<String>> responseHeaders) {
    var statusCodes = requireNonNull(declaredStatusCodes.get(route));
    var statusKey = String.valueOf(statusCode);
    if (!statusCodes.contains(statusKey)) {
      return ImmutableList.of(
          "Undeclared status "
              + statusKey
              + " for "
              + route.format()
              + "; expected "
              + statusCodes);
    }
    var spec = responseSpecs.get(new ResponseKey(route, statusKey));
    if (spec == null) {
      return ImmutableList.of(
          "No response definition declared for " + route.format() + " " + statusKey);
    }
    var violations = ImmutableList.<String>builder();
    violations.addAll(validateResponsePayload(route, statusKey, spec, contentType, body));
    if (responseHeaders != null) {
      violations.addAll(
          OpenApiHeaderValidator.validateHeaders(
              route, statusKey, spec.headerRules(), responseHeaders, jsonMapper));
    }
    return violations.build();
  }

  private static String formatAmbiguousRouteViolation(
      OpenApiRoute requestedRoute, ImmutableList<OpenApiRoute> candidates) {
    var matched = candidates.stream().map(OpenApiRoute::format).collect(toImmutableList());
    return "Ambiguous route: " + requestedRoute.format() + "; matched " + matched;
  }

  private ImmutableList<String> validateResponsePayload(
      OpenApiRoute route,
      String statusKey,
      ResponseSpec spec,
      @Nullable String contentType,
      String body) {
    if (!spec.declaresContent()) {
      return body.isEmpty()
          ? ImmutableList.of()
          : ImmutableList.of(
              "Header-only response "
                  + route.format()
                  + " "
                  + statusKey
                  + " must have an empty body");
    }
    if (spec.mediaSchemas().isEmpty()) {
      return ImmutableList.of(
          "No response content schemas declared for " + route.format() + " " + statusKey);
    }
    return validateMediaTypeAndBody(route, statusKey, spec.mediaSchemas(), contentType, body);
  }

  private static void assertNoViolations(
      String method, String path, int statusCode, ImmutableList<String> violations) {
    assertThat(violations)
        .withFailMessage(
            "OpenAPI contract violation(s) for %s %s (%d): %s",
            method, path, statusCode, violations)
        .isEmpty();
  }

  private static OpenApiContractValidator create(
      ParsedSpec parsedSpec, OpenApiPathMatcher pathMatcher) {
    return new OpenApiContractValidator(
        parsedSpec.routes(), parsedSpec.statusCodes(), parsedSpec.responseSpecs(), pathMatcher);
  }

  private static JsonMapper createJsonMapper() {
    return JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
  }

  private static SchemaRegistry createSchemaRegistry(String rawOpenApiJson) {
    return SchemaRegistry.withDefaultDialect(
        Dialects.getOpenApi31(),
        builder -> builder.schemas(ImmutableMap.of(SPEC_BASE_IRI, rawOpenApiJson)));
  }

  private static String readClasspathResource(String resourcePath) {
    var normalized = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
    var classLoader = OpenApiContractValidator.class.getClassLoader();
    try (var stream = classLoader.getResourceAsStream(normalized)) {
      if (stream == null) {
        throw new IllegalStateException("OpenAPI specification resource not found: " + normalized);
      }
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException ex) {
      throw new IllegalStateException(
          "Failed to read OpenAPI specification resource: " + normalized, ex);
    }
  }

  private static JsonNode parseStrictJsonObject(String body) {
    try {
      return jsonMapper.readTree(body);
    } catch (JacksonException ex) {
      throw new AssertionError("Response body is not valid JSON: " + body, ex);
    }
  }

  private static boolean hasDuplicateParameters(MediaType mediaType) {
    return mediaType.parameters().asMap().values().stream().anyMatch(values -> values.size() > 1);
  }

  private static String stripQuery(String path) {
    var queryIndex = path.indexOf('?');
    return queryIndex >= 0 ? path.substring(0, queryIndex) : path;
  }

  private ImmutableList<String> validateMediaTypeAndBody(
      OpenApiRoute route,
      String statusKey,
      ImmutableMap<String, Schema> mediaSchemas,
      @Nullable String contentType,
      String body) {
    var normalizedType = normalizeMediaType(contentType);
    if (normalizedType.isEmpty()) {
      return ImmutableList.of(
          "Invalid or missing Content-Type '"
              + contentType
              + "' for "
              + route.format()
              + " "
              + statusKey);
    }
    var schema = mediaSchemas.get(normalizedType.orElseThrow());
    if (schema == null) {
      return ImmutableList.of(
          "Unexpected Content-Type '"
              + contentType
              + "' for "
              + route.format()
              + " "
              + statusKey
              + "; expected one of "
              + mediaSchemas.keySet());
    }
    return validateJsonBody(schema, body);
  }

  private ImmutableList<String> validateJsonBody(Schema schema, String body) {
    if (body.isBlank()) {
      return ImmutableList.of("Response body must not be blank");
    }
    final JsonNode bodyNode;
    try {
      bodyNode = jsonMapper.readTree(body);
    } catch (JacksonException ex) {
      return ImmutableList.of("Response body is not valid JSON: " + ex.getOriginalMessage());
    }
    return schema.validate(bodyNode).stream().map(Error::getMessage).collect(toImmutableList());
  }

  private static ParsedSpec parseSpec(JsonNode root, SchemaRegistry schemaRegistry) {
    var routesBuilder = ImmutableSet.<OpenApiRoute>builder();
    var statusCodesBuilder = ImmutableMap.<OpenApiRoute, ImmutableSet<String>>builder();
    var specsBuilder = ImmutableMap.<ResponseKey, ResponseSpec>builder();
    for (var pathEntry : root.path("paths").properties()) {
      for (var operation : parsePathItem(pathEntry, root, schemaRegistry)) {
        routesBuilder.add(operation.route());
        statusCodesBuilder.put(operation.route(), operation.statusCodes());
        specsBuilder.putAll(operation.responseSpecs());
      }
    }
    return new ParsedSpec(routesBuilder.build(), statusCodesBuilder.build(), specsBuilder.build());
  }

  private static ImmutableList<ParsedOperation> parsePathItem(
      Map.Entry<String, JsonNode> pathEntry, JsonNode root, SchemaRegistry schemaRegistry) {
    var path = pathEntry.getKey();
    var operations = ImmutableList.<ParsedOperation>builder();
    for (var methodEntry : pathEntry.getValue().properties()) {
      var methodLower = methodEntry.getKey().toLowerCase(Locale.ROOT);
      if (HTTP_METHODS.contains(methodLower)) {
        operations.add(
            parseOperation(
                path, methodLower, methodEntry.getValue().path("responses"), root, schemaRegistry));
      }
    }
    return operations.build();
  }

  private static ParsedOperation parseOperation(
      String path,
      String methodLower,
      JsonNode responsesNode,
      JsonNode root,
      SchemaRegistry schemaRegistry) {
    var route = new OpenApiRoute(methodLower.toUpperCase(Locale.ROOT), path);
    var statusCodes = ImmutableSet.<String>builder();
    var specs = ImmutableMap.<ResponseKey, ResponseSpec>builder();
    for (var responseEntry : responsesNode.properties()) {
      var statusCode = responseEntry.getKey();
      statusCodes.add(statusCode);
      var baseLocation =
          SchemaLocation.of(SPEC_BASE_IRI)
              .append("paths")
              .append(path)
              .append(methodLower)
              .append("responses")
              .append(statusCode);
      var resolved =
          OpenApiHeaderValidator.resolveLocalRef(
              responseEntry.getValue(), baseLocation, root, SPEC_BASE_IRI, "response");
      var declaresContent = resolved.node().has("content");
      var mediaSchemas =
          declaresContent
              ? compileMediaSchemas(resolved, schemaRegistry)
              : ImmutableMap.<String, Schema>of();
      var headerRules =
          OpenApiHeaderValidator.compileHeaderRules(resolved, root, SPEC_BASE_IRI, schemaRegistry);
      specs.put(
          new ResponseKey(route, statusCode),
          new ResponseSpec(declaresContent, mediaSchemas, headerRules));
    }
    return new ParsedOperation(route, statusCodes.build(), specs.build());
  }

  private static ImmutableMap<String, Schema> compileMediaSchemas(
      ResolvedNode resolved, SchemaRegistry schemaRegistry) {
    var builder = ImmutableMap.<String, Schema>builder();
    for (var mediaEntry : resolved.node().path("content").properties()) {
      if (mediaEntry.getValue().path("schema").isMissingNode()) {
        continue;
      }
      var mediaType = mediaEntry.getKey().trim().toLowerCase(Locale.ROOT);
      var location =
          resolved.location().append("content").append(mediaEntry.getKey()).append("schema");
      builder.put(mediaType, schemaRegistry.getSchema(location));
    }
    return builder.build();
  }

  private record ResponseKey(OpenApiRoute route, String statusCode) {}

  private record ResponseSpec(
      boolean declaresContent,
      ImmutableMap<String, Schema> mediaSchemas,
      ImmutableList<HeaderRule> headerRules) {}

  private record ParsedOperation(
      OpenApiRoute route,
      ImmutableSet<String> statusCodes,
      ImmutableMap<ResponseKey, ResponseSpec> responseSpecs) {}

  private record ParsedSpec(
      ImmutableSet<OpenApiRoute> routes,
      ImmutableMap<OpenApiRoute, ImmutableSet<String>> statusCodes,
      ImmutableMap<ResponseKey, ResponseSpec> responseSpecs) {}
}
