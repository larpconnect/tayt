package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code POST /api/v1/studioRequests/{studioRequest}:reject},
 * enforcing closed-object deserialization matching {@code RejectStudioRequestPayload} in {@code
 * openapi.json} and redacting {@code privateReason} in {@link #toString()}.
 *
 * @param sharedReason optional nullable multi-line rejection feedback visible to the requester
 *     (1..500 chars after normalization; blank/null omitted)
 * @param privateReason optional nullable multi-line moderation note visible exclusively to Instance
 *     Admins (1..1000 chars after normalization; blank/null omitted; redacted in {@link
 *     #toString()})
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"sharedReason", "privateReason"})
@JsonDeserialize(using = RejectStudioRequestPayloadDeserializer.class)
public record RejectStudioRequestPayload(
    @Nullable String sharedReason, @Nullable String privateReason) {

  @Override
  public String toString() {
    return "RejectStudioRequestPayload[sharedReason="
        + sharedReason
        + ", privateReason="
        + (privateReason == null ? "null" : "[REDACTED]")
        + "]";
  }
}
