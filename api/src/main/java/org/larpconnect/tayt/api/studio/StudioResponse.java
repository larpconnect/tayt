package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import tools.jackson.databind.annotation.JsonSerialize;

/**
 * Immutable JSON payload representing a multi-tenant {@code Studio} resource (AIP-121, AIP-122),
 * matching the closed {@code Studio} schema in {@code openapi.json}.
 *
 * @param name canonical AIP-122 resource name ({@code studios/<uuidv4>})
 * @param alias unique non-UUID lowercase kebab-case Studio alias
 * @param displayName trimmed single-line Studio display name (1..120 chars)
 * @param description optional LF-normalized multi-line Studio description (1..2000 chars); omitted
 *     from JSON when {@code null}
 * @param viewerIsStudioAdmin whether the authenticated caller is a Studio Admin for this Studio
 * @param createTime RFC 3339 UTC timestamp when the Studio was created (AIP-142)
 * @param updateTime RFC 3339 UTC timestamp when the Studio was most recently updated (AIP-142)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
  "name",
  "alias",
  "displayName",
  "description",
  "viewerIsStudioAdmin",
  "createTime",
  "updateTime"
})
public record StudioResponse(
    String name,
    @JsonSerialize(using = StudioAliasSerializer.class) StudioAlias alias,
    String displayName,
    @Nullable String description,
    boolean viewerIsStudioAdmin,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant updateTime) {

  /** Validates canonical resource name, text bounds, control-character hygiene, and timestamps. */
  public StudioResponse {
    checkArgument(
        StudioValidationSupport.isCanonicalStudioName(name),
        "Studio name must match canonical studios/<uuidv4>: %s",
        name);
    StudioValidationSupport.requireDisplayName(displayName);
    if (description != null) {
      StudioValidationSupport.requireMultilineDescription(description);
    }
    checkArgument(!updateTime.isBefore(createTime), "updateTime must not precede createTime");
  }

  /** Builds the canonical AIP-122 Studio resource name for {@code publicStudioId}. */
  public static String canonicalName(PublicStudioId publicStudioId) {
    return "studios/" + publicStudioId.value();
  }

  /**
   * Returns the canonical relative HTTP {@code Location} URI ({@code /api/v1/studios/<uuidv4>}).
   */
  public URI locationUri() {
    return URI.create("/api/v1/" + name);
  }
}
