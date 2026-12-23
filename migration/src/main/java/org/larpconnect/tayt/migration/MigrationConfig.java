package org.larpconnect.tayt.migration;

import com.google.errorprone.annotations.Immutable;

/** Immutable connection and retry settings for the Flyway migration CLI. */
@Immutable
record MigrationConfig(
    String url,
    String username,
    String password,
    int connectRetries,
    int connectRetriesIntervalSeconds) {

  String sanitizedUrl() {
    var queryStart = url.indexOf('?');
    return queryStart >= 0 ? url.substring(0, queryStart) : url;
  }

  @Override
  public String toString() {
    return "MigrationConfig["
        + "url="
        + sanitizedUrl()
        + ", username="
        + username
        + ", password=[REDACTED]"
        + ", connectRetries="
        + connectRetries
        + ", connectRetriesIntervalSeconds="
        + connectRetriesIntervalSeconds
        + "]";
  }
}
