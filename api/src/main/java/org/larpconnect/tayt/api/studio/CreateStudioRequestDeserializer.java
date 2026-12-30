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
 * Strict Jackson 3 deserializer for {@link CreateStudioRequest} enforcing OpenAPI {@code
 * additionalProperties: false}, duplicate-key rejection, strict JSON string typing, and root
 * trailing-token rejection.
 */
final class CreateStudioRequestDeserializer extends StdDeserializer<CreateStudioRequest> {
  private static final String FIELD_DISPLAY_NAME = "displayName";
  private static final String FIELD_ALIAS = "alias";
  private static final String FIELD_DESCRIPTION = "description";
  private static final String FIELD_OWNER_EMAIL = "ownerEmail";
  private static final String FIELD_INVITE_TOKEN = "inviteToken";

  CreateStudioRequestDeserializer() {
    super(CreateStudioRequest.class);
  }

  @Override
  public CreateStudioRequest deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser, CreateStudioRequest.class, "Expected JSON object for CreateStudioRequest");
    }
    var seenFields = newFieldSet();
    @Nullable String displayName = null;
    @Nullable String alias = null;
    @Nullable String description = null;
    @Nullable String ownerEmail = null;
    @Nullable String inviteToken = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      switch (fieldName) {
        case FIELD_DISPLAY_NAME -> displayName = readRequiredStringField(parser, fieldName);
        case FIELD_ALIAS -> alias = readRequiredStringField(parser, fieldName);
        case FIELD_DESCRIPTION -> description = readRequiredStringField(parser, fieldName);
        case FIELD_OWNER_EMAIL -> ownerEmail = readRequiredStringField(parser, fieldName);
        case FIELD_INVITE_TOKEN -> inviteToken = readRequiredStringField(parser, fieldName);
        default ->
            throw MismatchedInputException.from(
                parser,
                CreateStudioRequest.class,
                "Unknown field in CreateStudioRequest: " + fieldName);
      }
    }
    requireClosedRootOrNestedObject(parser);
    return new CreateStudioRequest(displayName, alias, description, ownerEmail, inviteToken);
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedRootOrNestedObject(JsonParser parser) throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser, CreateStudioRequest.class, "Expected closing '}' for CreateStudioRequest");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequest.class,
          "Unexpected trailing JSON token after CreateStudioRequest");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequest.class,
          "Duplicate or missing field in CreateStudioRequest: " + fieldName);
    }
    return fieldName;
  }

  private static String readRequiredStringField(JsonParser parser, String fieldName)
      throws JacksonException {
    if (parser.nextToken() != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          CreateStudioRequest.class,
          "Expected string value for CreateStudioRequest." + fieldName);
    }
    return parser.getString();
  }
}
