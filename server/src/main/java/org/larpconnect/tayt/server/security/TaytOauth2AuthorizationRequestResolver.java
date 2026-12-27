package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.api.web.InvalidRequestPathException;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.server.auth.AuthFlowSupport;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;

/**
 * Custom {@link OAuth2AuthorizationRequestResolver} building Google OIDC authorization requests
 * with PKCE {@code S256} and hashed OIDC {@code nonce} parameters from the {@link
 * GoogleLoginPreparation.Prepared} metadata resolved by {@link Oauth2CeremonyGuardFilter}.
 */
final class TaytOauth2AuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {
  static final String ATTR_PROVIDER_ID = "tayt_provider_id";
  static final String ATTR_PERSISTED_REDIRECT_URI = "tayt_redirect_uri";

  private static final String PKCE_METHOD_S256 = "S256";

  private final GoogleOidcSettings googleOidcSettings;
  private final AuthHttpSettings authHttpSettings;
  private final OpaqueTokenGenerator opaqueTokenGenerator;

  private TaytOauth2AuthorizationRequestResolver(
      GoogleOidcSettings googleOidcSettings,
      AuthHttpSettings authHttpSettings,
      OpaqueTokenGenerator opaqueTokenGenerator) {
    this.googleOidcSettings = googleOidcSettings;
    this.authHttpSettings = authHttpSettings;
    this.opaqueTokenGenerator = opaqueTokenGenerator;
  }

  static TaytOauth2AuthorizationRequestResolver create(
      GoogleOidcSettings googleOidcSettings,
      AuthHttpSettings authHttpSettings,
      OpaqueTokenGenerator opaqueTokenGenerator) {
    return new TaytOauth2AuthorizationRequestResolver(
        googleOidcSettings, authHttpSettings, opaqueTokenGenerator);
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
    if (!"GET".equalsIgnoreCase(request.getMethod())) {
      return null;
    }
    String normalizedPath;
    try {
      normalizedPath = ApiProblemSupport.normalizeGuardPath(request);
    } catch (InvalidRequestPathException ex) {
      return null;
    }
    if (!AuthCeremonyRoutes.GOOGLE_LOGIN_PATH.equals(normalizedPath)) {
      return null;
    }
    return resolve(request, GoogleLoginInitiator.GOOGLE_REGISTRATION_ID);
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest resolve(
      HttpServletRequest request, String clientRegistrationId) {
    if (!GoogleLoginInitiator.GOOGLE_REGISTRATION_ID.equals(clientRegistrationId)) {
      return null;
    }
    var attribute = request.getAttribute(SecurityRequestAttributes.PREPARED_GOOGLE_LOGIN);
    if (!(attribute instanceof GoogleLoginPreparation.Prepared prepared)) {
      return null;
    }
    return buildAuthorizationRequest(prepared);
  }

  private OAuth2AuthorizationRequest buildAuthorizationRequest(
      GoogleLoginPreparation.Prepared prepared) {
    var rawNonce = opaqueTokenGenerator.nextToken();
    var pkceCodeVerifier = opaqueTokenGenerator.nextToken();
    var additionalParams = createMutableMap();
    additionalParams.put(
        PkceParameterNames.CODE_CHALLENGE, TokenDigests.pkceS256Challenge(pkceCodeVerifier));
    additionalParams.put(PkceParameterNames.CODE_CHALLENGE_METHOD, PKCE_METHOD_S256);
    additionalParams.put(OidcParameterNames.NONCE, TokenDigests.pkceS256Challenge(rawNonce));

    var redirectUri = AuthFlowSupport.resolveCallbackRedirectUri(authHttpSettings.publicBaseUrl());
    var attributes = createMutableMap();
    attributes.put(
        OAuth2ParameterNames.REGISTRATION_ID, GoogleLoginInitiator.GOOGLE_REGISTRATION_ID);
    attributes.put(PkceParameterNames.CODE_VERIFIER, pkceCodeVerifier);
    attributes.put(OidcParameterNames.NONCE, rawNonce);
    attributes.put(ATTR_PROVIDER_ID, prepared.providerId());
    attributes.put(ATTR_PERSISTED_REDIRECT_URI, redirectUri);

    return OAuth2AuthorizationRequest.authorizationCode()
        .authorizationUri(prepared.metadata().authorizationEndpoint().toString())
        .clientId(googleOidcSettings.clientId())
        .redirectUri(redirectUri)
        .scopes(SecurityRequestAttributes.OIDC_SCOPES)
        .state(opaqueTokenGenerator.nextToken())
        .additionalParameters(additionalParams)
        .attributes(attributes)
        .build();
  }

  private static Map<String, Object> createMutableMap() {
    return new LinkedHashMap<>();
  }
}
