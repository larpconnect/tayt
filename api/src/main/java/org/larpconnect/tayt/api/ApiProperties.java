package org.larpconnect.tayt.api;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.*} HTTP-layer configuration properties projected into {@link AuthHttpSettings}.
 *
 * <p>Uses Spring Boot's default {@code ignoreUnknownFields = true} because {@code tayt.*} is the
 * shared application root prefix containing sibling namespaces ({@code tayt.database.*}, {@code
 * tayt.health.*}, {@code tayt.profile.*}, and {@code tayt.auth.google.*}) bound by other modules.
 *
 * @param publicBaseUrl canonical public HTTP(S) base URL of the application
 * @param auth HTTP authentication cookie and session settings under {@code tayt.auth.*}
 */
@Immutable
@ConfigurationProperties("tayt")
public record ApiProperties(
    @DefaultValue("http://localhost:8080") String publicBaseUrl, @DefaultValue Auth auth) {

  /**
   * Projects these bound properties into a validated, Spring-free {@link AuthHttpSettings} record.
   *
   * @return immutable validated {@link AuthHttpSettings}
   */
  public AuthHttpSettings toAuthHttpSettings() {
    return new AuthHttpSettings(
        AuthHttpSettings.parsePublicBaseUrl(publicBaseUrl),
        AuthHttpSettings.resolveCookieName(auth.session().cookieName()),
        auth.session().ttl(),
        AuthHttpSettings.resolveOauthStateCookieName(auth.oauthState().cookieName()));
  }

  /**
   * Bound {@code tayt.auth.*} HTTP cookie configuration.
   *
   * @param session browser session cookie settings under {@code tayt.auth.session.*}
   * @param oauthState OIDC login correlation cookie settings under {@code tayt.auth.oauth-state.*}
   */
  @Immutable
  public record Auth(@DefaultValue Session session, @DefaultValue OauthState oauthState) {}

  /**
   * Bound {@code tayt.auth.session.*} browser session cookie configuration.
   *
   * @param cookieName base name of the {@code HttpOnly} browser session cookie
   * @param ttl browser session lifetime
   */
  @Immutable
  public record Session(
      @DefaultValue("tayt_session") String cookieName, @DefaultValue("24h") Duration ttl) {}

  /**
   * Bound {@code tayt.auth.oauth-state.*} OIDC correlation cookie configuration.
   *
   * @param cookieName base name of the {@code HttpOnly} OIDC login correlation cookie
   */
  @Immutable
  public record OauthState(@DefaultValue("tayt_oauth_state") String cookieName) {}
}
