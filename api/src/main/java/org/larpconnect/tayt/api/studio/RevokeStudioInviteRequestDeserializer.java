package org.larpconnect.tayt.api.studio;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Strict Jackson 3 deserializer for {@link RevokeStudioInviteRequest} enforcing OpenAPI {@code
 * additionalProperties: false} (empty JSON object {@code {}} only), non-null object typing, and
 * root trailing-token rejection.
 */
final class RevokeStudioInviteRequestDeserializer
    extends StdDeserializer<RevokeStudioInviteRequest> {

  RevokeStudioInviteRequestDeserializer() {
    super(RevokeStudioInviteRequest.class);
  }

  @Override
  public RevokeStudioInviteRequest deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          RevokeStudioInviteRequest.class,
          "Expected JSON object for RevokeStudioInviteRequest");
    }
    var nextToken = parser.nextToken();
    if (nextToken == JsonToken.PROPERTY_NAME) {
      throw MismatchedInputException.from(
          parser,
          RevokeStudioInviteRequest.class,
          "Unknown request field in RevokeStudioInviteRequest");
    }
    if (nextToken != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          RevokeStudioInviteRequest.class,
          "Expected closing '}' for RevokeStudioInviteRequest");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          RevokeStudioInviteRequest.class,
          "Unexpected trailing JSON token after RevokeStudioInviteRequest");
    }
    return new RevokeStudioInviteRequest();
  }

  @Override
  public RevokeStudioInviteRequest getNullValue(DeserializationContext ctxt)
      throws JacksonException {
    throw MismatchedInputException.from(
        ctxt.getParser(),
        RevokeStudioInviteRequest.class,
        "Revoke studio invite request must be a JSON object");
  }
}
