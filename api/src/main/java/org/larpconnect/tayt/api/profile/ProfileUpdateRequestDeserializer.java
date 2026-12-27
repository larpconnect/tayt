package org.larpconnect.tayt.api.profile;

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
 * Strict Jackson 3 deserializer for {@link ProfileUpdateRequest} enforcing OpenAPI {@code
 * additionalProperties: false}, duplicate-key rejection, strict JSON string typing, and root
 * trailing-token rejection.
 */
final class ProfileUpdateRequestDeserializer extends StdDeserializer<ProfileUpdateRequest> {
  private static final String FIELD_DISPLAY_NAME = "displayName";
  private static final String FIELD_PRONOUNS = "pronouns";
  private static final String FIELD_BACKGROUND = "background";

  ProfileUpdateRequestDeserializer() {
    super(ProfileUpdateRequest.class);
  }

  @Override
  public ProfileUpdateRequest deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser, ProfileUpdateRequest.class, "Expected JSON object for ProfileUpdateRequest");
    }
    var seenFields = newFieldSet();
    @Nullable String displayName = null;
    @Nullable String pronouns = null;
    @Nullable String background = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      var value = readRequiredStringField(parser, fieldName);
      switch (fieldName) {
        case FIELD_DISPLAY_NAME -> displayName = value;
        case FIELD_PRONOUNS -> pronouns = value;
        case FIELD_BACKGROUND -> background = value;
        default ->
            throw MismatchedInputException.from(
                parser,
                ProfileUpdateRequest.class,
                "Unknown field in ProfileUpdateRequest: " + fieldName);
      }
    }
    requireClosedRootOrNestedObject(parser);
    return new ProfileUpdateRequest(displayName, pronouns, background);
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedRootOrNestedObject(JsonParser parser) throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser, ProfileUpdateRequest.class, "Expected closing '}' for ProfileUpdateRequest");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          ProfileUpdateRequest.class,
          "Unexpected trailing JSON token after ProfileUpdateRequest");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          ProfileUpdateRequest.class,
          "Duplicate or missing field in ProfileUpdateRequest: " + fieldName);
    }
    return fieldName;
  }

  private static String readRequiredStringField(JsonParser parser, String fieldName)
      throws JacksonException {
    if (parser.nextToken() != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          ProfileUpdateRequest.class,
          "Expected string value for ProfileUpdateRequest." + fieldName);
    }
    return parser.getString();
  }
}
