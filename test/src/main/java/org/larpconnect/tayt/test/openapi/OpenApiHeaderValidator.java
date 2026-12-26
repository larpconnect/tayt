package org.larpconnect.tayt.test.openapi;

import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.util.Collection;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Compiles and validates OpenAPI 3.1 response header definitions and local {@code $ref} pointers.
 */
final class OpenApiHeaderValidator {
  private static final Splitter POINTER_SPLITTER = Splitter.on('/');
  private static final ImmutableList<String> COMPOSITE_SCHEMA_KEYWORDS =
      ImmutableList.of("oneOf", "anyOf", "allOf");

  private OpenApiHeaderValidator() {}

  static ResolvedNode resolveLocalRef(
      JsonNode node, SchemaLocation defaultLocation, JsonNode root, String baseIri, String kind) {
    if (!node.has("$ref")) {
      return new ResolvedNode(node, defaultLocation);
    }
    var refPointer = node.path("$ref").asString();
    if (!refPointer.startsWith("#/")) {
      throw new IllegalStateException("Unsupported non-local " + kind + " $ref: " + refPointer);
    }
    var current = root;
    for (var rawSegment : POINTER_SPLITTER.split(refPointer.substring(2))) {
      var decoded = rawSegment.replace("~1", "/").replace("~0", "~");
      current = current.path(decoded);
      if (current.isMissingNode()) {
        throw new IllegalStateException("Broken local " + kind + " $ref pointer: " + refPointer);
      }
    }
    return new ResolvedNode(current, SchemaLocation.of(baseIri + refPointer));
  }

  static ImmutableList<HeaderRule> compileHeaderRules(
      ResolvedNode resolvedResponse, JsonNode root, String baseIri, SchemaRegistry schemaRegistry) {
    var headersNode = resolvedResponse.node().path("headers");
    if (headersNode.isMissingNode() || !headersNode.isObject()) {
      return ImmutableList.of();
    }
    var rules = ImmutableList.<HeaderRule>builder();
    for (var entry : headersNode.properties()) {
      var defaultLocation = resolvedResponse.location().append("headers").append(entry.getKey());
      var resolvedHeader =
          resolveLocalRef(entry.getValue(), defaultLocation, root, baseIri, "header");
      rules.add(compileHeaderRule(entry.getKey(), resolvedHeader, root, baseIri, schemaRegistry));
    }
    return rules.build();
  }

  static ImmutableList<String> validateHeaders(
      OpenApiRoute route,
      String statusKey,
      ImmutableList<HeaderRule> rules,
      Map<String, ? extends Collection<String>> responseHeaders,
      JsonMapper jsonMapper) {
    if (rules.isEmpty()) {
      return ImmutableList.of();
    }
    var violations = ImmutableList.<String>builder();
    for (var rule : rules) {
      var values = findHeaderValues(responseHeaders, rule.name());
      if (values.isEmpty()) {
        if (rule.required()) {
          violations.add(
              "Missing required response header '"
                  + rule.name()
                  + "' for "
                  + route.format()
                  + " "
                  + statusKey);
        }
        continue;
      }
      for (var value : values) {
        validateHeaderValue(route, statusKey, rule, value, jsonMapper, violations);
      }
    }
    return violations.build();
  }

  private static HeaderRule compileHeaderRule(
      String name,
      ResolvedNode resolvedHeader,
      JsonNode root,
      String baseIri,
      SchemaRegistry schemaRegistry) {
    var headerNode = resolvedHeader.node();
    var required = headerNode.path("required").asBoolean(false);
    var rawSchemaNode = headerNode.path("schema");
    if (rawSchemaNode.isMissingNode() || !rawSchemaNode.isObject()) {
      return new HeaderRule(name, required, null, false, ImmutableSet.of());
    }
    var resolvedSchema =
        resolveLocalRef(
            rawSchemaNode,
            resolvedHeader.location().append("schema"),
            root,
            baseIri,
            "header schema");
    var schema = schemaRegistry.getSchema(resolvedSchema.location());
    var requireUriFormat = "uri".equals(resolvedSchema.node().path("format").asString(""));
    var expectedTypes = collectDeclaredTypes(resolvedSchema.node(), root, baseIri);
    return new HeaderRule(name, required, schema, requireUriFormat, expectedTypes);
  }

  private static ImmutableSet<String> collectDeclaredTypes(
      JsonNode schemaNode, JsonNode root, String baseIri) {
    var types = ImmutableSet.<String>builder();
    collectDeclaredTypesInto(schemaNode, root, baseIri, types);
    return types.build();
  }

  private static void collectDeclaredTypesInto(
      JsonNode rawNode, JsonNode root, String baseIri, ImmutableSet.Builder<String> types) {
    var node =
        resolveLocalRef(rawNode, SchemaLocation.of(baseIri), root, baseIri, "header schema").node();
    addTypeNode(node.path("type"), types);
    for (var keyword : COMPOSITE_SCHEMA_KEYWORDS) {
      var branches = node.path(keyword);
      if (branches.isArray()) {
        for (var branch : branches) {
          collectDeclaredTypesInto(branch, root, baseIri, types);
        }
      }
    }
  }

  private static void addTypeNode(JsonNode typeNode, ImmutableSet.Builder<String> types) {
    if (typeNode.isString()) {
      types.add(typeNode.asString());
    } else if (typeNode.isArray()) {
      for (var item : typeNode) {
        if (item.isString()) {
          types.add(item.asString());
        }
      }
    }
  }

  private static ImmutableList<String> findHeaderValues(
      Map<String, ? extends Collection<String>> responseHeaders, String headerName) {
    return responseHeaders.entrySet().stream()
        .filter(entry -> headerName.equalsIgnoreCase(entry.getKey()))
        .flatMap(entry -> entry.getValue().stream())
        .collect(toImmutableList());
  }

  private static void validateHeaderValue(
      OpenApiRoute route,
      String statusKey,
      HeaderRule rule,
      String value,
      JsonMapper jsonMapper,
      ImmutableList.Builder<String> violations) {
    var schema = rule.schema();
    if (schema != null) {
      var node = toHeaderValueNode(value, rule.expectedTypes(), jsonMapper);
      for (Error error : schema.validate(node)) {
        violations.add(
            "Invalid response header '"
                + rule.name()
                + "' for "
                + route.format()
                + " "
                + statusKey
                + ": "
                + error.getMessage());
      }
    }
    if (rule.requireUriFormat() && !isValidAbsoluteUri(value)) {
      violations.add(
          "Invalid response header '"
              + rule.name()
              + "' for "
              + route.format()
              + " "
              + statusKey
              + ": expected an absolute URI");
    }
  }

  private static JsonNode toHeaderValueNode(
      String value, ImmutableSet<String> expectedTypes, JsonMapper jsonMapper) {
    var nodeFactory = jsonMapper.getNodeFactory();
    if (expectedTypes.contains("boolean") && isBooleanLiteral(value)) {
      return nodeFactory.booleanNode("true".equals(value));
    }
    if (expectedTypes.contains("integer")) {
      var intValue = tryParseInteger(value);
      if (intValue != null) {
        return nodeFactory.numberNode(intValue);
      }
    }
    if (expectedTypes.contains("number")) {
      var numberValue = tryParseNumber(value);
      if (numberValue != null) {
        return nodeFactory.numberNode(numberValue);
      }
    }
    return nodeFactory.stringNode(value);
  }

  private static boolean isBooleanLiteral(String value) {
    return "true".equals(value) || "false".equals(value);
  }

  private static @Nullable BigInteger tryParseInteger(String value) {
    if (value.isEmpty() || value.charAt(0) == '+') {
      return null;
    }
    try {
      return new BigInteger(value);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static @Nullable BigDecimal tryParseNumber(String value) {
    if (value.isEmpty() || value.charAt(0) == '+') {
      return null;
    }
    try {
      return new BigDecimal(value);
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static boolean isValidAbsoluteUri(String value) {
    try {
      var uri = URI.create(value);
      return uri.getScheme() != null
          && uri.getRawAuthority() != null
          && !uri.getRawAuthority().isBlank();
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  record ResolvedNode(JsonNode node, SchemaLocation location) {}

  record HeaderRule(
      String name,
      boolean required,
      @Nullable Schema schema,
      boolean requireUriFormat,
      ImmutableSet<String> expectedTypes) {}
}
