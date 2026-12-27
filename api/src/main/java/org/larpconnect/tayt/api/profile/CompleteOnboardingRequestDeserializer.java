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
 * Strict Jackson 3 deserializer for {@link CompleteOnboardingRequest} enforcing OpenAPI {@code
 * additionalProperties: false}, required {@code profile}, duplicate-key rejection, strict typing,
 * and root trailing-token rejection.
 */
final class CompleteOnboardingRequestDeserializer
    extends StdDeserializer<CompleteOnboardingRequest> {
  private static final String FIELD_PROFILE = "profile";
  private static final String FIELD_UPDATE_MASK = "updateMask";

  CompleteOnboardingRequestDeserializer() {
    super(CompleteOnboardingRequest.class);
  }

  @Override
  public CompleteOnboardingRequest deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Expected JSON object for CompleteOnboardingRequest");
    }
    var seenFields = newFieldSet();
    @Nullable ProfileUpdateRequest profile = null;
    @Nullable String updateMask = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      switch (fieldName) {
        case FIELD_PROFILE -> profile = readProfileField(parser, ctxt);
        case FIELD_UPDATE_MASK -> updateMask = readUpdateMaskField(parser);
        default ->
            throw MismatchedInputException.from(
                parser,
                CompleteOnboardingRequest.class,
                "Unknown field in CompleteOnboardingRequest: " + fieldName);
      }
    }
    requireClosedObjectWithoutTrailingTokens(parser);
    if (profile == null) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Missing required field 'profile' in CompleteOnboardingRequest");
    }
    return new CompleteOnboardingRequest(profile, updateMask);
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedObjectWithoutTrailingTokens(JsonParser parser)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Expected closing '}' for CompleteOnboardingRequest");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Unexpected trailing JSON token after CompleteOnboardingRequest");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Duplicate or missing field in CompleteOnboardingRequest: " + fieldName);
    }
    return fieldName;
  }

  private static ProfileUpdateRequest readProfileField(
      JsonParser parser, DeserializationContext ctxt) throws JacksonException {
    if (parser.nextToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Expected JSON object for CompleteOnboardingRequest.profile");
    }
    return ctxt.readValue(parser, ProfileUpdateRequest.class);
  }

  private static String readUpdateMaskField(JsonParser parser) throws JacksonException {
    if (parser.nextToken() != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          CompleteOnboardingRequest.class,
          "Expected string value for CompleteOnboardingRequest.updateMask");
    }
    return parser.getString();
  }
}
