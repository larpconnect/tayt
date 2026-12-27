package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Immutable curated pronoun preset row read from {@code tayt_admin.pronoun_presets}.
 *
 * @param id internal UUIDv7 preset identifier ({@code tayt_admin.pronoun_presets.id})
 * @param label non-blank trimmed preset label ({@code tayt_admin.pronoun_presets.label})
 * @param sortOrder strictly positive deterministic display order ({@code
 *     tayt_admin.pronoun_presets.sort_order})
 */
@Immutable
public record PronounPresetRecord(EntityId id, String label, int sortOrder) {
  /** Validates single-line non-blank preset label and strictly positive sort order. */
  public PronounPresetRecord {
    label =
        UserDatabaseSupport.normalizeSingleLine(
            "label", label, UserDatabaseSupport.MAX_PRONOUNS_LENGTH);
    sortOrder = UserDatabaseSupport.requirePositiveSortOrder(sortOrder);
  }
}
