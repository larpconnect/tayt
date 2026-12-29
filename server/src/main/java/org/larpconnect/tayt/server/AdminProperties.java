package org.larpconnect.tayt.server;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.collect.ImmutableList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.admin.*} platform administration properties projected into {@link
 * AdminBootstrapSettings}.
 *
 * @param bootstrapEmails configured verified User email addresses reconciled as Instance Admins
 */
@ConfigurationProperties(prefix = "tayt.admin", ignoreUnknownFields = false)
public record AdminProperties(@DefaultValue @Nullable List<String> bootstrapEmails) {
  /** Defensively copies bound bootstrap emails into an immutable list, rejecting null elements. */
  public AdminProperties {
    bootstrapEmails = copyBootstrapEmails(bootstrapEmails);
  }

  /**
   * Projects these bound properties into a validated, Spring-free {@link AdminBootstrapSettings}
   * record.
   *
   * @return immutable validated {@link AdminBootstrapSettings}
   */
  public AdminBootstrapSettings toAdminBootstrapSettings() {
    return AdminBootstrapSettings.fromRawEmails(copyBootstrapEmails(bootstrapEmails));
  }

  private static ImmutableList<String> copyBootstrapEmails(@Nullable List<String> rawEmails) {
    if (rawEmails == null) {
      return ImmutableList.of();
    }
    var builder = ImmutableList.<String>builder();
    // Spring Boot YAML binding can populate null list elements at runtime (e.g. `- null`)
    // despite @NullMarked, so check element types defensively before copying into ImmutableList.
    for (Object entry : rawEmails) {
      checkArgument(
          entry instanceof String, "tayt.admin.bootstrap-emails must not contain null entries");
      builder.add((String) entry);
    }
    return builder.build();
  }
}
