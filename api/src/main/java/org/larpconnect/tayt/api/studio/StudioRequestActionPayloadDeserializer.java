package org.larpconnect.tayt.api.studio;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Strict Jackson 3 deserializer for {@link StudioRequestActionPayload} enforcing OpenAPI {@code
 * additionalProperties: false} (empty JSON object {@code {}} only), non-null object typing, and
 * root trailing-token rejection.
 */
final class StudioRequestActionPayloadDeserializer
    extends StdDeserializer<StudioRequestActionPayload> {

  StudioRequestActionPayloadDeserializer() {
    super(StudioRequestActionPayload.class);
  }

  @Override
  public StudioRequestActionPayload deserialize(JsonParser parser, DeserializationContext ctxt)
      throws JacksonException {
    if (parser.currentToken() != JsonToken.START_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          StudioRequestActionPayload.class,
          "Expected JSON object for StudioRequestActionPayload");
    }
    var nextToken = parser.nextToken();
    if (nextToken == JsonToken.PROPERTY_NAME) {
      throw MismatchedInputException.from(
          parser,
          StudioRequestActionPayload.class,
          "Unknown request field in StudioRequestActionPayload");
    }
    if (nextToken != JsonToken.END_OBJECT) {
      throw MismatchedInputException.from(
          parser,
          StudioRequestActionPayload.class,
          "Expected closing '}' for StudioRequestActionPayload");
    }
    if (parser.streamReadContext().inRoot() && parser.nextToken() != null) {
      throw MismatchedInputException.from(
          parser,
          StudioRequestActionPayload.class,
          "Unexpected trailing JSON token after StudioRequestActionPayload");
    }
    return new StudioRequestActionPayload();
  }

  @Override
  public StudioRequestActionPayload getNullValue(DeserializationContext ctxt)
      throws JacksonException {
    throw MismatchedInputException.from(
        ctxt.getParser(),
        StudioRequestActionPayload.class,
        "Studio request action payload must be a JSON object");
  }
}
