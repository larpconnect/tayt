package org.larpconnect.tayt.api.profile;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Immutable JSON payload representing a curated pronoun preset resource (AIP-121, AIP-140),
 * matching the closed {@code PronounPreset} schema in {@code openapi.json}.
 *
 * @param name canonical AIP-122 resource name ({@code pronounPresets/<uuidv7>})
 * @param displayName human-readable preset label (1..100 chars, single-line)
 */
@Immutable
@JsonPropertyOrder({"name", "displayName"})
public record PronounPresetResponse(String name, String displayName) {

  /** Validates canonical UUIDv7 resource name, displayName bounds, and control-character rules. */
  public PronounPresetResponse {
    if (!ProfileValidationSupport.isCanonicalPronounPresetName(name)) {
      throw new IllegalArgumentException(
          "PronounPreset name must match canonical pronounPresets/<uuidv7>: " + name);
    }
    ProfileValidationSupport.requireSingleLineText(
        "displayName", displayName, ProfileValidationSupport.MAX_PRONOUNS_LENGTH);
  }

  /** Builds the canonical AIP-122 PronounPreset resource name for {@code id}. */
  public static String canonicalName(EntityId id) {
    return "pronounPresets/" + id.value();
  }
}
