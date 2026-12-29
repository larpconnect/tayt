package org.larpconnect.tayt.server;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.auth.google.*} OIDC configuration properties projected into {@link
 * GoogleOidcSettings}.
 *
 * @param clientId optional Google OAuth 2.0 client identifier (empty when unconfigured)
 * @param clientSecret optional Google OAuth 2.0 client secret (empty when unconfigured)
 * @param issuerUri OIDC issuer URI (blank falls back to Google's canonical issuer)
 * @param authorizationRequestTtl positive lifetime for single-use authorization handshake rows
 * @param httpConnectTimeout positive outbound OIDC HTTP connect timeout
 * @param httpReadTimeout positive outbound OIDC HTTP read timeout
 */
@Immutable
@ConfigurationProperties(prefix = "tayt.auth.google", ignoreUnknownFields = false)
public record GoogleOidcProperties(
    @DefaultValue("") String clientId,
    @DefaultValue("") String clientSecret,
    @DefaultValue("https://accounts.google.com") String issuerUri,
    @DefaultValue("10m") Duration authorizationRequestTtl,
    @DefaultValue("5s") Duration httpConnectTimeout,
    @DefaultValue("5s") Duration httpReadTimeout) {

  /**
   * Projects these bound properties into a validated, Spring-free {@link GoogleOidcSettings}
   * record.
   *
   * @return immutable validated {@link GoogleOidcSettings}
   */
  public GoogleOidcSettings toGoogleOidcSettings() {
    return new GoogleOidcSettings(
        clientId,
        clientSecret,
        GoogleOidcSettings.parseIssuerUri(issuerUri),
        authorizationRequestTtl,
        httpConnectTimeout,
        httpReadTimeout);
  }

  @Override
  public String toString() {
    return "GoogleOidcProperties[clientId="
        + clientId
        + ", clientSecret=[REDACTED], issuerUri="
        + GoogleOidcSettings.sanitizeIssuerUriForMessage(issuerUri)
        + ", authorizationRequestTtl="
        + authorizationRequestTtl
        + ", httpConnectTimeout="
        + httpConnectTimeout
        + ", httpReadTimeout="
        + httpReadTimeout
        + "]";
  }
}
