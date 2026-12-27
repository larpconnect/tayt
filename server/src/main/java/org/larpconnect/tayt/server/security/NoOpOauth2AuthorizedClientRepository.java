package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;

/**
 * Deliberate no-op {@link OAuth2AuthorizedClientRepository} ensuring upstream Google OAuth2 access
 * and refresh tokens are never persisted in memory, HTTP sessions, or PostgreSQL.
 */
final class NoOpOauth2AuthorizedClientRepository implements OAuth2AuthorizedClientRepository {
  private NoOpOauth2AuthorizedClientRepository() {}

  static NoOpOauth2AuthorizedClientRepository create() {
    return new NoOpOauth2AuthorizedClientRepository();
  }

  @Override
  // Required by OAuth2AuthorizedClientRepository.loadAuthorizedClient generic return signature.
  @SuppressWarnings("TypeParameterUnusedInFormals")
  public <T extends OAuth2AuthorizedClient> @Nullable T loadAuthorizedClient(
      String clientRegistrationId, @Nullable Authentication principal, HttpServletRequest request) {
    return null;
  }

  @Override
  public void saveAuthorizedClient(
      OAuth2AuthorizedClient authorizedClient,
      Authentication principal,
      HttpServletRequest request,
      HttpServletResponse response) {
    // Deliberately discard upstream OAuth2 access and refresh tokens.
  }

  @Override
  public void removeAuthorizedClient(
      String clientRegistrationId,
      @Nullable Authentication principal,
      HttpServletRequest request,
      HttpServletResponse response) {
    // No authorized client state is stored.
  }
}
