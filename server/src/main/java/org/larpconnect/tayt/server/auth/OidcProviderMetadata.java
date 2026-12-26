package org.larpconnect.tayt.server.auth;

import com.google.errorprone.annotations.Immutable;
import java.net.URI;

/**
 * Immutable OIDC provider metadata resolved lazily from {@code /.well-known/openid-configuration}.
 *
 * @param issuer validated OIDC issuer identifier matching the configured issuer URI
 * @param authorizationEndpoint absolute HTTP(S) authorization endpoint URI
 * @param tokenEndpoint absolute HTTP(S) token exchange endpoint URI
 * @param jwksUri absolute HTTP(S) JSON Web Key Set URI
 */
@Immutable
public record OidcProviderMetadata(
    String issuer, URI authorizationEndpoint, URI tokenEndpoint, URI jwksUri) {
  /** Validates non-blank issuer and absolute HTTP(S) provider endpoint URIs. */
  public OidcProviderMetadata {
    issuer = issuer.trim();
    if (issuer.isEmpty()) {
      throw new IllegalArgumentException("issuer must not be blank");
    }
    GoogleOidcSettings.validateAbsoluteHttpUri("authorizationEndpoint", authorizationEndpoint);
    GoogleOidcSettings.validateAbsoluteHttpUri("tokenEndpoint", tokenEndpoint);
    GoogleOidcSettings.validateAbsoluteHttpUri("jwksUri", jwksUri);
  }
}
