package org.larpconnect.tayt.api.profile;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicUserId;

/**
 * Immutable JSON payload representing a User's singleton {@code Profile} resource (AIP-156),
 * matching the closed {@code Profile} schema in {@code openapi.json}.
 *
 * @param name canonical AIP-122 resource name ({@code users/<uuidv4>/profile})
 * @param displayName non-blank single-line display name (1..200 chars)
 * @param pronouns optional single-line pronouns (1..100 chars); omitted from JSON when {@code null}
 * @param background optional LF-normalized multi-line background bio (1..2000 chars); omitted from
 *     JSON when {@code null}
 * @param updateTime RFC 3339 UTC timestamp of the most recent Profile update (AIP-142)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"name", "displayName", "pronouns", "background", "updateTime"})
public record ProfileResponse(
    String name,
    String displayName,
    @Nullable String pronouns,
    @Nullable String background,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant updateTime) {

  /** Validates canonical resource name, text bounds, and control-character hygiene. */
  public ProfileResponse {
    if (!ProfileValidationSupport.isCanonicalProfileName(name)) {
      throw new IllegalArgumentException(
          "Profile name must match canonical users/<uuidv4>/profile: " + name);
    }
    ProfileValidationSupport.requireSingleLineText(
        "displayName", displayName, ProfileValidationSupport.MAX_DISPLAY_NAME_LENGTH);
    if (pronouns != null) {
      ProfileValidationSupport.requireSingleLineText(
          "pronouns", pronouns, ProfileValidationSupport.MAX_PRONOUNS_LENGTH);
    }
    if (background != null) {
      ProfileValidationSupport.requireMultilineBackground(background);
    }
  }

  /** Builds the canonical AIP-122 Profile resource name for {@code publicUserId}. */
  public static String canonicalName(PublicUserId publicUserId) {
    return "users/" + publicUserId.value() + "/profile";
  }
}
