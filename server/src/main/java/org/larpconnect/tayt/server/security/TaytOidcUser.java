package org.larpconnect.tayt.server.security;

import com.google.common.collect.ImmutableList;
import java.util.Collection;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Immutable {@link OidcUser} returned by {@link TaytOidcUserService} carrying the resolved {@link
 * TaytAuthenticatedPrincipal}, the freshly minted ephemeral raw session token (emitted once as an
 * {@code HttpOnly} cookie by {@link TaytOauth2AuthenticationSuccessHandler}), and the explicit
 * {@code ROLE_USER} plus {@code FactorGrantedAuthority} authorities.
 */
final class TaytOidcUser implements OidcUser {
  private final TaytAuthenticatedPrincipal principal;
  private final String rawSessionToken;
  private final ImmutableList<GrantedAuthority> authorities;
  private final OidcIdToken idToken;

  private TaytOidcUser(
      TaytAuthenticatedPrincipal principal,
      String rawSessionToken,
      ImmutableList<GrantedAuthority> authorities,
      OidcIdToken idToken) {
    this.principal = principal;
    this.rawSessionToken = rawSessionToken;
    this.authorities = authorities;
    this.idToken = idToken;
  }

  static TaytOidcUser create(
      TaytAuthenticatedPrincipal principal,
      String rawSessionToken,
      ImmutableList<GrantedAuthority> authorities,
      OidcIdToken idToken) {
    return new TaytOidcUser(principal, rawSessionToken, authorities, idToken);
  }

  TaytAuthenticatedPrincipal principal() {
    return principal;
  }

  String rawSessionToken() {
    return rawSessionToken;
  }

  @Override
  public Map<String, Object> getClaims() {
    return idToken.getClaims();
  }

  @Override
  public @Nullable OidcUserInfo getUserInfo() {
    return null;
  }

  @Override
  public OidcIdToken getIdToken() {
    return idToken;
  }

  @Override
  public Map<String, Object> getAttributes() {
    return idToken.getClaims();
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return authorities;
  }

  @Override
  public String getName() {
    return principal.getName();
  }
}
