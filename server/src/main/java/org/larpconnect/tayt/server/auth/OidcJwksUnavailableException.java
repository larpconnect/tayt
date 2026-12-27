package org.larpconnect.tayt.server.auth;

import org.springframework.security.oauth2.jwt.JwtException;

/**
 * {@link JwtException} subclass signalling that an OIDC ID token could not be verified because the
 * upstream provider's JWKS endpoint was unreachable or failed with an I/O or server error (mapped
 * to HTTP {@code 503 Service Unavailable} rather than {@code 401 Unauthorized}).
 */
public final class OidcJwksUnavailableException extends JwtException {
  private static final long serialVersionUID = 1L;

  /** Creates a new {@link OidcJwksUnavailableException} wrapping the remote JWKS failure cause. */
  public OidcJwksUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
