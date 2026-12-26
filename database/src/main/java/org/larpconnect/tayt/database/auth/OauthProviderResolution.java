package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of resolving an enabled OIDC provider row against the configured issuer URI. */
@Immutable
public sealed interface OauthProviderResolution
    permits OauthProviderResolution.Resolved,
        OauthProviderResolution.Unavailable,
        OauthProviderResolution.IssuerMismatch {

  /**
   * Enabled provider matches the configured issuer URI (or was initialized once while unbound).
   *
   * @param provider resolved immutable provider row
   */
  @Immutable
  record Resolved(OauthProviderRecord provider) implements OauthProviderResolution {}

  /** Provider row is missing or disabled. */
  @Immutable
  record Unavailable() implements OauthProviderResolution {}

  /**
   * Provider already has identities or handshakes bound to a different immutable {@code
   * issuer_uri}.
   *
   * @param persistedIssuerUri issuer URI currently persisted in {@code tayt_admin.oauth_providers}
   * @param configuredIssuerUri issuer URI configured in the runtime environment
   */
  @Immutable
  record IssuerMismatch(String persistedIssuerUri, String configuredIssuerUri)
      implements OauthProviderResolution {}
}
