package org.larpconnect.tayt.api.auth;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.PublicUserId;
import tools.jackson.databind.annotation.JsonSerialize;

/**
 * Immutable JSON payload representing an authenticated User's public identity and primary email.
 *
 * <p>Accepts only an external RFC 9562 UUIDv4 {@link PublicUserId} so internal UUIDv7 database keys
 * cannot cross into public HTTP responses.
 *
 * @param id external RFC 9562 UUIDv4 public identifier ({@code tayt_user.users.public_id})
 * @param displayName non-blank User profile display name
 * @param primaryEmail verified primary email address
 */
@Immutable
@JsonPropertyOrder({"id", "displayName", "primaryEmail"})
public record AuthenticatedUserResponse(
    @JsonSerialize(using = PublicUserIdSerializer.class) PublicUserId id,
    String displayName,
    String primaryEmail) {
  /**
   * Validates non-blank display name and basic email syntax matching OpenAPI {@code format: email}
   * constraints.
   */
  public AuthenticatedUserResponse {
    if (displayName.isBlank()) {
      throw new IllegalArgumentException("displayName must not be blank");
    }
    if (!isValidBasicEmail(primaryEmail)) {
      throw new IllegalArgumentException("primaryEmail must be a valid email address");
    }
  }

  private static boolean isValidBasicEmail(String email) {
    if (email.isEmpty() || containsWhitespace(email)) {
      return false;
    }
    var atIndex = email.indexOf('@');
    if (atIndex <= 0 || atIndex != email.lastIndexOf('@')) {
      return false;
    }
    return isValidDomain(email.substring(atIndex + 1));
  }

  private static boolean containsWhitespace(String value) {
    return value.chars().anyMatch(Character::isWhitespace);
  }

  private static boolean isValidDomain(String domain) {
    var dotIndex = domain.indexOf('.');
    return dotIndex > 0 && !domain.endsWith(".") && !domain.contains("..");
  }
}
