package org.larpconnect.tayt.api.studio;

import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Strict Jackson 3 deserializer for {@link CreateStudioRequestPayload} enforcing OpenAPI {@code
 * additionalProperties: false}, duplicate-key rejection, strict string/null typing, and root
 * trailing-token rejection.
 */
final class CreateStudioRequestPayloadDeserializer
    extends StdDeserializer<CreateStudioRequestPayload> {
  private static final String FIELD_DISPLAY_NAME = "displayName";
  private static final String FIELD_ALIAS = "alias";
  private static final String FIELD_DESCRIPTION = "description";
  private static final String FIELD_REQUEST_NOTE = "requestNote";

  CreateStudioRequestPayloadDeserializer() {
    super(CreateStudioRequestPayload.class);
  }

  @Override
  public CreateStudioRequestPayload deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequestPayload.class,
          "Expected JSON object for CreateStudioRequestPayload");
    }
    var seenFields = newFieldSet();
    @Nullable String displayName = null;
    @Nullable String alias = null;
    @Nullable String description = null;
    @Nullable String requestNote = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      switch (fieldName) {
        case FIELD_DISPLAY_NAME -> displayName = readRequiredStringField(parser);
        case FIELD_ALIAS -> alias = readRequiredStringField(parser);
        case FIELD_DESCRIPTION -> description = readNullableStringField(parser);
        case FIELD_REQUEST_NOTE -> requestNote = readNullableStringField(parser);
        default ->
            throw MismatchedInputException.from(
                parser,
                CreateStudioRequestPayload.class,
                "Unknown request field in CreateStudioRequestPayload");
      }
    }
    requireClosedRootOrNestedObject(parser);
    return new CreateStudioRequestPayload(displayName, alias, description, requestNote);
  }

  @Override
  public CreateStudioRequestPayload getNullValue(DeserializationContext ctxt)
      throws JacksonException {
    throw MismatchedInputException.from(
        ctxt.getParser(),
        CreateStudioRequestPayload.class,
        "CreateStudioRequestPayload must be a JSON object");
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedRootOrNestedObject(JsonParser parser) throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequestPayload.class,
          "Expected closing '}' for CreateStudioRequestPayload");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequestPayload.class,
          "Unexpected trailing JSON token after CreateStudioRequestPayload");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequestPayload.class,
          "Duplicate or missing request field in CreateStudioRequestPayload");
    }
    return fieldName;
  }

  private static String readRequiredStringField(JsonParser parser) throws JacksonException {
    if (parser.nextToken() != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequestPayload.class,
          "Expected string value for CreateStudioRequestPayload field");
    }
    return parser.getString();
  }

  private static @Nullable String readNullableStringField(JsonParser parser)
      throws JacksonException {
    var token = parser.nextToken();
    if (token == JsonToken.VALUE_NULL) {
      return null;
    }
    if (token != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequestPayload.class,
          "Expected string or null value for CreateStudioRequestPayload optional field");
    }
    return parser.getString();
  }
}
