package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioAlias;

/**
 * Validated, normalized command for {@code POST /api/v1/studios} passed to {@link
 * StudioService#createStudio}.
 *
 * @param displayName trimmed single-line Studio display name (1..120 chars)
 * @param alias validated non-UUID lowercase kebab-case {@link StudioAlias}
 * @param description optional LF-normalized trimmed description (1..2000 chars)
 * @param ownerEmail optional lowercase normalized verified owner email (Instance Admin only)
 */
@Immutable
public record CreateStudioCommand(
    String displayName,
    StudioAlias alias,
    Optional<String> description,
    Optional<String> ownerEmail) {

  /** Validates display name, optional description, and optional normalized email invariants. */
  public CreateStudioCommand {
    StudioValidationSupport.requireDisplayName(displayName);
    description.ifPresent(StudioValidationSupport::requireMultilineDescription);
    ownerEmail.ifPresent(StudioValidationSupport::requireNormalizedEmail);
  }
}
