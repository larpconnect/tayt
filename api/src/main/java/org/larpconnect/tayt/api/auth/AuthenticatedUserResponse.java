package org.larpconnect.tayt.api.auth;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;
import tools.jackson.databind.annotation.JsonSerialize;

/**
 * Immutable JSON payload representing an authenticated User's public identity and primary email.
 *
 * <p>Accepts only an external RFC 9562 UUIDv4 {@link PublicUserId} so internal UUIDv7 database keys
 * cannot cross into public HTTP responses.
 *
 * @param id external RFC 9562 UUIDv4 public identifier ({@code tayt_user.users.public_id})
 * @param displayName non-blank User profile display name (at most 200 characters, no control chars)
 * @param primaryEmail verified primary email address (at most 254 characters, no control chars)
 * @param onboardingCompleted whether the authenticated User has completed initial Profile
 *     onboarding
 * @param instanceAdmin whether the authenticated User holds platform-wide Instance Admin privileges
 */
@Immutable
@JsonPropertyOrder({"id", "displayName", "primaryEmail", "onboardingCompleted", "instanceAdmin"})
public record AuthenticatedUserResponse(
    @JsonSerialize(using = PublicUserIdSerializer.class) PublicUserId id,
    String displayName,
    String primaryEmail,
    boolean onboardingCompleted,
    boolean instanceAdmin) {
  static final int MAX_DISPLAY_NAME_LENGTH = 200;

  /**
   * Validates non-blank display name, basic email syntax, max lengths, and absence of control
   * characters matching OpenAPI constraints.
   */
  public AuthenticatedUserResponse {
    if (displayName.isBlank()
        || displayName.length() > MAX_DISPLAY_NAME_LENGTH
        || ControlCharacters.containsControlChar(displayName)) {
      throw new IllegalArgumentException(
          "displayName must be non-blank, at most "
              + MAX_DISPLAY_NAME_LENGTH
              + " chars, without control characters");
    }
    if (!BasicEmails.isValid(primaryEmail)) {
      throw new IllegalArgumentException("primaryEmail must be a valid email address");
    }
  }
}
