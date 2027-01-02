package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable closed empty-object JSON request payload for {@code POST
 * /api/v1/studioRequests/{studioRequest}:cancel} and {@code POST
 * /api/v1/studioRequests/{studioRequest}:approve}, enforcing OpenAPI {@code additionalProperties:
 * false} when a request body is supplied while allowing omitted empty HTTP bodies via optional
 * binding.
 */
@Immutable
@JsonDeserialize(using = StudioRequestActionPayloadDeserializer.class)
public record StudioRequestActionPayload() {}
