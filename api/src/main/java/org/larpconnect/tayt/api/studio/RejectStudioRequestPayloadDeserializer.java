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
 * Strict Jackson 3 deserializer for {@link RejectStudioRequestPayload} enforcing OpenAPI {@code
 * additionalProperties: false}, duplicate-key rejection, strict string/null typing, non-null object
 * typing, and root trailing-token rejection.
 */
final class RejectStudioRequestPayloadDeserializer
    extends StdDeserializer<RejectStudioRequestPayload> {
  private static final String FIELD_SHARED_REASON = "sharedReason";
  private static final String FIELD_PRIVATE_REASON = "privateReason";

  RejectStudioRequestPayloadDeserializer() {
    super(RejectStudioRequestPayload.class);
  }

  @Override
  public RejectStudioRequestPayload deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          RejectStudioRequestPayload.class,
          "Expected JSON object for RejectStudioRequestPayload");
    }
    var seenFields = newFieldSet();
    @Nullable String sharedReason = null;
    @Nullable String privateReason = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      switch (fieldName) {
        case FIELD_SHARED_REASON -> sharedReason = readNullableStringField(parser);
        case FIELD_PRIVATE_REASON -> privateReason = readNullableStringField(parser);
        default ->
            throw MismatchedInputException.from(
                parser,
                RejectStudioRequestPayload.class,
                "Unknown request field in RejectStudioRequestPayload");
      }
    }
    requireClosedRootOrNestedObject(parser);
    return new RejectStudioRequestPayload(sharedReason, privateReason);
  }

  @Override
  public RejectStudioRequestPayload getNullValue(DeserializationContext ctxt)
      throws JacksonException {
    throw MismatchedInputException.from(
        ctxt.getParser(),
        RejectStudioRequestPayload.class,
        "RejectStudioRequestPayload must be a JSON object");
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedRootOrNestedObject(JsonParser parser) throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          RejectStudioRequestPayload.class,
          "Expected closing '}' for RejectStudioRequestPayload");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          RejectStudioRequestPayload.class,
          "Unexpected trailing JSON token after RejectStudioRequestPayload");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          RejectStudioRequestPayload.class,
          "Duplicate or missing request field in RejectStudioRequestPayload");
    }
    return fieldName;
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
          RejectStudioRequestPayload.class,
          "Expected string or null value for RejectStudioRequestPayload field");
    }
    return parser.getString();
  }
}
