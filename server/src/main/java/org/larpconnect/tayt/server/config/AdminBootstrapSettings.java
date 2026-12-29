package org.larpconnect.tayt.server.config;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Validated, Spring-free Instance Admin bootstrap settings projected from {@code tayt.admin.*}.
 *
 * @param bootstrapEmails immutable deduplicated set of stripped, lowercase verified email addresses
 *     reconciled additively into {@code tayt_admin.instance_admins}
 */
@Immutable
public record AdminBootstrapSettings(ImmutableSet<String> bootstrapEmails) {
  /** Maximum RFC 5321 email length accepted for bootstrap administrator addresses. */
  public static final int MAX_EMAIL_LENGTH = BasicEmails.MAX_LENGTH;

  /** Validates that every configured bootstrap email is already normalized and well-formed. */
  public AdminBootstrapSettings {
    for (var email : bootstrapEmails) {
      if (!email.equals(BasicEmails.normalize(email)) || !BasicEmails.isValid(email)) {
        throw new IllegalArgumentException(
            "tayt.admin.bootstrap-emails entries must be valid normalized email addresses");
      }
    }
  }

  /**
   * Returns an empty {@link AdminBootstrapSettings} with zero configured bootstrap emails.
   *
   * @return empty {@link AdminBootstrapSettings}
   */
  public static AdminBootstrapSettings empty() {
    return new AdminBootstrapSettings(ImmutableSet.of());
  }

  /**
   * Normalizes and validates raw configured bootstrap email strings into an immutable {@link
   * AdminBootstrapSettings}.
   *
   * @param rawEmails configured raw email entries
   * @return validated {@link AdminBootstrapSettings}
   */
  public static AdminBootstrapSettings fromRawEmails(ImmutableList<String> rawEmails) {
    var normalized = ImmutableSet.<String>builder();
    for (var raw : rawEmails) {
      normalized.add(normalizeAndValidateEmail(raw));
    }
    return new AdminBootstrapSettings(normalized.build());
  }

  /** Returns {@code true} when zero bootstrap administrator emails are configured. */
  public boolean isEmpty() {
    return bootstrapEmails.isEmpty();
  }

  /**
   * Returns {@code true} when {@code verifiedEmail} (stripped and lowercased) is present in {@link
   * #bootstrapEmails()}.
   *
   * @param verifiedEmail verified User email address from OIDC claims
   * @return {@code true} if the email matches a configured bootstrap Instance Admin
   */
  public boolean matchesEmail(String verifiedEmail) {
    if (bootstrapEmails.isEmpty()) {
      return false;
    }
    return bootstrapEmails.contains(BasicEmails.normalize(verifiedEmail));
  }

  /** Normalizes one raw bootstrap email entry and validates control-char and basic email syntax. */
  public static String normalizeAndValidateEmail(String raw) {
    if (ControlCharacters.containsControlChar(raw)) {
      throw new IllegalArgumentException(
          "tayt.admin.bootstrap-emails must not contain control characters");
    }
    var normalized = BasicEmails.normalize(raw);
    if (!BasicEmails.isValid(normalized)) {
      throw new IllegalArgumentException(
          "tayt.admin.bootstrap-emails contains a blank or malformed email address");
    }
    return normalized;
  }
}
