package org.larpconnect.tayt.server.security;

import java.net.URI;
import java.util.Map;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.OidcTokenExchangeResult;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;

/**
 * Spring Security {@link OAuth2AccessTokenResponseClient} delegating authorization code + PKCE
 * verifier exchange to {@link GoogleOidcClient} outside any database transaction, discarding
 * upstream access and refresh tokens immediately and returning only {@code id_token} alongside a
 * placeholder non-persisted token value required by {@code OAuth2LoginAuthenticationFilter}.
 */
final class TaytOauth2AccessTokenResponseClient
    implements OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> {
  private static final String DISCARDED_ACCESS_TOKEN_PLACEHOLDER = "discarded";

  private final GoogleOidcClient googleOidcClient;

  private TaytOauth2AccessTokenResponseClient(GoogleOidcClient googleOidcClient) {
    this.googleOidcClient = googleOidcClient;
  }

  static TaytOauth2AccessTokenResponseClient create(GoogleOidcClient googleOidcClient) {
    return new TaytOauth2AccessTokenResponseClient(googleOidcClient);
  }

  @Override
  public OAuth2AccessTokenResponse getTokenResponse(
      OAuth2AuthorizationCodeGrantRequest grantRequest) {
    var authRequest = grantRequest.getAuthorizationExchange().getAuthorizationRequest();
    var authResponse = grantRequest.getAuthorizationExchange().getAuthorizationResponse();
    var tokenEndpoint =
        URI.create(grantRequest.getClientRegistration().getProviderDetails().getTokenUri());
    var pkceVerifier = authRequest.getAttribute(PkceParameterNames.CODE_VERIFIER);
    var persistedRedirectUri =
        authRequest.getAttribute(
            TaytOauth2AuthorizationRequestResolver.ATTR_PERSISTED_REDIRECT_URI);
    var redirectUri =
        persistedRedirectUri instanceof String resolved ? resolved : authRequest.getRedirectUri();
    var code = authResponse.getCode();
    if (code == null
        || code.isBlank()
        || !(pkceVerifier instanceof String resolvedVerifier)
        || redirectUri == null) {
      throw TaytOauth2ProblemException.unauthorized("Incomplete OAuth token exchange parameters");
    }
    var result =
        googleOidcClient.exchangeAuthorizationCode(
            tokenEndpoint, code, resolvedVerifier, redirectUri);
    return mapTokenExchangeResult(result);
  }

  private static OAuth2AccessTokenResponse mapTokenExchangeResult(OidcTokenExchangeResult result) {
    return switch (result) {
      case OidcTokenExchangeResult.Exchanged(var idToken) ->
          OAuth2AccessTokenResponse.withToken(DISCARDED_ACCESS_TOKEN_PLACEHOLDER)
              .tokenType(OAuth2AccessToken.TokenType.BEARER)
              .scopes(SecurityRequestAttributes.OIDC_SCOPES)
              .additionalParameters(Map.of(OidcParameterNames.ID_TOKEN, idToken))
              .build();
      case OidcTokenExchangeResult.Failed(var reason) ->
          throw TaytOauth2ProblemException.unauthorized(reason);
      case OidcTokenExchangeResult.Unavailable(var detail) ->
          throw TaytOauth2ProblemException.serviceUnavailable(detail);
    };
  }
}
