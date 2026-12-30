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
 * Strict Jackson 3 deserializer for {@link CreateStudioInviteRequest} enforcing OpenAPI {@code
 * additionalProperties: false}, duplicate-key rejection, strict JSON string typing, and root
 * trailing-token rejection.
 */
final class CreateStudioInviteRequestDeserializer
    extends StdDeserializer<CreateStudioInviteRequest> {
  private static final String FIELD_RESTRICTED_EMAIL = "restrictedEmail";
  private static final String FIELD_LABEL = "label";

  CreateStudioInviteRequestDeserializer() {
    super(CreateStudioInviteRequest.class);
  }

  @Override
  public CreateStudioInviteRequest deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioInviteRequest.class,
          "Expected JSON object for CreateStudioInviteRequest");
    }
    var seenFields = newFieldSet();
    @Nullable String restrictedEmail = null;
    @Nullable String label = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      switch (fieldName) {
        case FIELD_RESTRICTED_EMAIL -> restrictedEmail = readRequiredStringField(parser);
        case FIELD_LABEL -> label = readRequiredStringField(parser);
        default ->
            throw MismatchedInputException.from(
                parser,
                CreateStudioInviteRequest.class,
                "Unknown request field in CreateStudioInviteRequest");
      }
    }
    requireClosedRootOrNestedObject(parser);
    return new CreateStudioInviteRequest(restrictedEmail, label);
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedRootOrNestedObject(JsonParser parser) throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioInviteRequest.class,
          "Expected closing '}' for CreateStudioInviteRequest");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioInviteRequest.class,
          "Unexpected trailing JSON token after CreateStudioInviteRequest");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioInviteRequest.class,
          "Duplicate or missing request field in CreateStudioInviteRequest");
    }
    return fieldName;
  }

  private static String readRequiredStringField(JsonParser parser) throws JacksonException {
    if (parser.nextToken() != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioInviteRequest.class,
          "Expected string value for CreateStudioInviteRequest field");
    }
    return parser.getString();
  }
}
