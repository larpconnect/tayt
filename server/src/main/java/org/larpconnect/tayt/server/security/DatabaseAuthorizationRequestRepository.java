package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.AuthFlowSupport;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.web.util.UrlUtils;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Stateless {@link AuthorizationRequestRepository} backed by {@code
 * tayt_admin.oauth_authorization_requests} using SHA-256 {@code state_hash} and {@code
 * browser_binding_hash} (from the {@code tayt_oauth_state} cookie) with zero {@code HttpSession}
 * usage.
 *
 * <p>{@link #removeAuthorizationRequest} atomically executes TX 1 ({@code DELETE ... RETURNING})
 * before Spring Security performs outbound OIDC token exchange or JWKS verification.
 */
final class DatabaseAuthorizationRequestRepository
    implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final GoogleOidcSettings googleOidcSettings;
  private final AuthHttpSettings authHttpSettings;
  private final SessionCookieSupport cookieSupport;
  private final OpaqueTokenGenerator opaqueTokenGenerator;
  private final Clock clock;

  private DatabaseAuthorizationRequestRepository(
      AdminAuthBulkhead adminAuthBulkhead,
      GoogleOidcSettings googleOidcSettings,
      AuthHttpSettings authHttpSettings,
      SessionCookieSupport cookieSupport,
      OpaqueTokenGenerator opaqueTokenGenerator,
      Clock clock) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.googleOidcSettings = googleOidcSettings;
    this.authHttpSettings = authHttpSettings;
    this.cookieSupport = cookieSupport;
    this.opaqueTokenGenerator = opaqueTokenGenerator;
    this.clock = clock;
  }

  static DatabaseAuthorizationRequestRepository create(
      AdminAuthBulkhead adminAuthBulkhead,
      GoogleOidcSettings googleOidcSettings,
      AuthHttpSettings authHttpSettings,
      SessionCookieSupport cookieSupport,
      OpaqueTokenGenerator opaqueTokenGenerator,
      Clock clock) {
    return new DatabaseAuthorizationRequestRepository(
        adminAuthBulkhead,
        googleOidcSettings,
        authHttpSettings,
        cookieSupport,
        opaqueTokenGenerator,
        clock);
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
    return null;
  }

  @Override
  public void saveAuthorizationRequest(
      @Nullable OAuth2AuthorizationRequest authorizationRequest,
      HttpServletRequest request,
      HttpServletResponse response) {
    if (authorizationRequest == null) {
      return;
    }
    var state = authorizationRequest.getState();
    var redirectUri = authorizationRequest.getRedirectUri();
    var providerId =
        authorizationRequest.getAttribute(TaytOauth2AuthorizationRequestResolver.ATTR_PROVIDER_ID);
    var rawNonce = authorizationRequest.getAttribute(OidcParameterNames.NONCE);
    var pkceCodeVerifier = authorizationRequest.getAttribute(PkceParameterNames.CODE_VERIFIER);
    if (state == null
        || redirectUri == null
        || !(providerId instanceof EntityId resolvedProviderId)
        || !(rawNonce instanceof String resolvedNonce)
        || !(pkceCodeVerifier instanceof String resolvedVerifier)) {
      throw new IllegalStateException("Incomplete OAuth2AuthorizationRequest attributes");
    }
    persistHandshakeAndSetCookie(
        state, resolvedProviderId, resolvedNonce, resolvedVerifier, redirectUri, response);
  }

  @Override
  public @Nullable OAuth2AuthorizationRequest removeAuthorizationRequest(
      HttpServletRequest request, HttpServletResponse response) {
    var state = request.getParameter(OAuth2ParameterNames.STATE);
    var cookieHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.COOKIE);
    var rawBindingToken = cookieSupport.extractOauthStateToken(cookieHeaders);
    if (state == null || state.isBlank() || rawBindingToken == null || rawBindingToken.isBlank()) {
      return null;
    }
    var requestCallbackUri = parseRequestCallbackUri(request);
    var consumed =
        adminAuthBulkhead.consumeAuthorizationRequest(
            TokenDigests.sha256(state), TokenDigests.sha256(rawBindingToken), clock.instant());
    if (consumed.isEmpty()) {
      return null;
    }
    request.setAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE, true);
    return reconstructAuthorizationRequest(state, consumed.orElseThrow(), requestCallbackUri);
  }

  private void persistHandshakeAndSetCookie(
      String state,
      EntityId providerId,
      String rawNonce,
      String pkceCodeVerifier,
      String redirectUri,
      HttpServletResponse response) {
    var rawBindingToken = opaqueTokenGenerator.nextToken();
    var createdAt = clock.instant();
    var expiresAt = createdAt.plus(googleOidcSettings.authorizationRequestTtl());
    adminAuthBulkhead.saveAuthorizationRequest(
        TokenDigests.sha256(state),
        TokenDigests.sha256(rawBindingToken),
        providerId,
        rawNonce,
        pkceCodeVerifier,
        redirectUri,
        createdAt,
        expiresAt);
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        cookieSupport.formatOauthStateCookie(
            rawBindingToken, googleOidcSettings.authorizationRequestTtl()));
  }

  private OAuth2AuthorizationRequest reconstructAuthorizationRequest(
      String state, OauthAuthorizationRequestRecord record, String requestCallbackUri) {
    var expectedRedirectUri =
        AuthFlowSupport.resolveCallbackRedirectUri(authHttpSettings.publicBaseUrl());
    if (!expectedRedirectUri.equals(record.redirectUri())) {
      throw TaytOauth2ProblemException.unauthorized("Invalid OAuth callback redirect URI");
    }
    var attributes = createAttributeMap();
    attributes.put(
        OAuth2ParameterNames.REGISTRATION_ID, GoogleLoginInitiator.GOOGLE_REGISTRATION_ID);
    attributes.put(OidcParameterNames.NONCE, record.nonce());
    attributes.put(PkceParameterNames.CODE_VERIFIER, record.pkceCodeVerifier());
    attributes.put(TaytOauth2AuthorizationRequestResolver.ATTR_PROVIDER_ID, record.providerId());
    attributes.put(
        TaytOauth2AuthorizationRequestResolver.ATTR_PERSISTED_REDIRECT_URI, record.redirectUri());

    // Synthetic placeholder required by OAuth2AuthorizationRequest.Builder; never contacted on
    // callback because token exchange uses ClientRegistration.providerDetails.tokenUri.
    return OAuth2AuthorizationRequest.authorizationCode()
        .authorizationUri(googleOidcSettings.issuerUriString() + "/authorize")
        .clientId(googleOidcSettings.clientId())
        .redirectUri(requestCallbackUri)
        .scopes(SecurityRequestAttributes.OIDC_SCOPES)
        .state(state)
        .attributes(attributes)
        .build();
  }

  private static String parseRequestCallbackUri(HttpServletRequest request) {
    try {
      return UriComponentsBuilder.fromUriString(UrlUtils.buildFullRequestUrl(request))
          .replaceQuery(null)
          .build()
          .toUriString();
    } catch (IllegalArgumentException ex) {
      throw TaytOauth2ProblemException.badRequest("Invalid OAuth callback request URI");
    }
  }

  private static Map<String, Object> createAttributeMap() {
    return new LinkedHashMap<>();
  }
}
