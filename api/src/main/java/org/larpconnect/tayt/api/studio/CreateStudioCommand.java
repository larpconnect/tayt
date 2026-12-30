package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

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
 * @param ownerEmail optional lowercase normalized verified owner email (Instance Admin only;
 *     mutually exclusive with {@code inviteToken})
 * @param inviteToken optional 43-character Base64URL single-use Studio magic-link invite token
 *     (mutually exclusive with {@code ownerEmail})
 */
@Immutable
public record CreateStudioCommand(
    String displayName,
    StudioAlias alias,
    Optional<String> description,
    Optional<String> ownerEmail,
    Optional<String> inviteToken) {

  /**
   * Validates display name, optional description, optional normalized email, optional invite token,
   * and mutual exclusion between {@code ownerEmail} and {@code inviteToken}.
   */
  public CreateStudioCommand {
    StudioValidationSupport.requireDisplayName(displayName);
    description.ifPresent(StudioValidationSupport::requireMultilineDescription);
    ownerEmail.ifPresent(StudioValidationSupport::requireNormalizedEmail);
    inviteToken.ifPresent(StudioValidationSupport::requireInviteToken);
    checkArgument(
        ownerEmail.isEmpty() || inviteToken.isEmpty(),
        "ownerEmail and inviteToken must not both be specified");
  }

  @Override
  public String toString() {
    return "CreateStudioCommand[displayName="
        + displayName
        + ", alias="
        + alias
        + ", description="
        + description
        + ", ownerEmail="
        + ownerEmail
        + ", inviteToken=[REDACTED]]";
  }
}
