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
 * Strict Jackson 3 deserializer for {@link InspectStudioInviteRequest} enforcing OpenAPI {@code
 * additionalProperties: false}, duplicate-key rejection, strict JSON string typing, and root
 * trailing-token rejection.
 */
final class InspectStudioInviteRequestDeserializer
    extends StdDeserializer<InspectStudioInviteRequest> {
  private static final String FIELD_INVITE_TOKEN = "inviteToken";

  InspectStudioInviteRequestDeserializer() {
    super(InspectStudioInviteRequest.class);
  }

  @Override
  public InspectStudioInviteRequest deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          InspectStudioInviteRequest.class,
          "Expected JSON object for InspectStudioInviteRequest");
    }
    var seenFields = newFieldSet();
    @Nullable String inviteToken = null;
    while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
      var fieldName = requireUniqueField(parser, seenFields);
      if (FIELD_INVITE_TOKEN.equals(fieldName)) {
        inviteToken = readRequiredStringField(parser);
      } else {
        throw MismatchedInputException.from(
            parser,
            InspectStudioInviteRequest.class,
            "Unknown request field in InspectStudioInviteRequest");
      }
    }
    requireClosedRootOrNestedObject(parser);
    return new InspectStudioInviteRequest(inviteToken);
  }

  private static Set<String> newFieldSet() {
    return new HashSet<>();
  }

  private static void requireClosedRootOrNestedObject(JsonParser parser) throws JacksonException {
    if (parser.currentToken() != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          InspectStudioInviteRequest.class,
          "Expected closing '}' for InspectStudioInviteRequest");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          InspectStudioInviteRequest.class,
          "Unexpected trailing JSON token after InspectStudioInviteRequest");
    }
  }

  private static String requireUniqueField(JsonParser parser, Set<String> seenFields)
      throws JacksonException {
    var fieldName = parser.currentName();
    if (fieldName == null || !seenFields.add(fieldName)) {
      throw MismatchedInputException.from(
          parser,
          InspectStudioInviteRequest.class,
          "Duplicate or missing request field in InspectStudioInviteRequest");
    }
    return fieldName;
  }

  private static String readRequiredStringField(JsonParser parser) throws JacksonException {
    if (parser.nextToken() != JsonToken.VALUE_STRING) {
      throw MismatchedInputException.from(
          parser,
          InspectStudioInviteRequest.class,
          "Expected string value for InspectStudioInviteRequest.inviteToken");
    }
    return parser.getString();
  }
}
