package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioAlias;

/**
 * Validated, normalized command for {@code POST /api/v1/studioRequests} passed to {@link
 * StudioRequestService#createStudioRequest}.
 *
 * @param displayName trimmed single-line proposed Studio display name (1..120 chars)
 * @param alias validated non-UUID lowercase kebab-case {@link StudioAlias}
 * @param description optional LF-normalized trimmed public description (1..2000 chars)
 * @param requestNote optional LF-normalized trimmed note to Instance Admins (1..1000 chars)
 */
@Immutable
public record CreateStudioRequestCommand(
    String displayName,
    StudioAlias alias,
    Optional<String> description,
    Optional<String> requestNote) {

  /** Validates display name and optional normalized multiline fields. */
  public CreateStudioRequestCommand {
    StudioValidationSupport.requireDisplayName(displayName);
    description.ifPresent(val ->
        StudioValidationSupport.requireNormalizedMultilineField(
            "description", val, StudioValidationSupport.MAX_DESCRIPTION_LENGTH));
    requestNote.ifPresent(val ->
        StudioValidationSupport.requireNormalizedMultilineField(
            "requestNote", val, StudioValidationSupport.MAX_REQUEST_NOTE_LENGTH));
  }
}
