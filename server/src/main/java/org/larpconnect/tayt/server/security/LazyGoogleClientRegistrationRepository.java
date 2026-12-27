package org.larpconnect.tayt.server.security;

import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.server.auth.AuthFlowSupport;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

/**
 * Lazy, optional-at-boot {@link ClientRegistrationRepository} resolving Google's OIDC metadata on
 * demand via {@link GoogleLoginInitiator} without performing network discovery during {@code
 * ApplicationContext} startup.
 */
final class LazyGoogleClientRegistrationRepository implements ClientRegistrationRepository {
  static final String METADATA_PROVIDER_ID = "tayt_provider_id";

  private final GoogleOidcSettings googleOidcSettings;
  private final AuthHttpSettings authHttpSettings;
  private final GoogleLoginInitiator loginInitiator;

  private LazyGoogleClientRegistrationRepository(
      GoogleOidcSettings googleOidcSettings,
      AuthHttpSettings authHttpSettings,
      GoogleLoginInitiator loginInitiator) {
    this.googleOidcSettings = googleOidcSettings;
    this.authHttpSettings = authHttpSettings;
    this.loginInitiator = loginInitiator;
  }

  static LazyGoogleClientRegistrationRepository create(
      GoogleOidcSettings googleOidcSettings,
      AuthHttpSettings authHttpSettings,
      GoogleLoginInitiator loginInitiator) {
    return new LazyGoogleClientRegistrationRepository(
        googleOidcSettings, authHttpSettings, loginInitiator);
  }

  @Override
  public @Nullable ClientRegistration findByRegistrationId(String registrationId) {
    if (!GoogleLoginInitiator.GOOGLE_REGISTRATION_ID.equals(registrationId)) {
      return null;
    }
    return switch (loginInitiator.prepareCallback()) {
      case GoogleLoginPreparation.Prepared(var providerId, var metadata) ->
          ClientRegistration.withRegistrationId(GoogleLoginInitiator.GOOGLE_REGISTRATION_ID)
              .clientId(googleOidcSettings.clientId())
              .clientSecret(googleOidcSettings.clientSecret())
              .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
              .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
              .redirectUri(
                  AuthFlowSupport.resolveCallbackRedirectUri(authHttpSettings.publicBaseUrl()))
              .scope(SecurityRequestAttributes.OIDC_SCOPES)
              .authorizationUri(metadata.authorizationEndpoint().toString())
              .tokenUri(metadata.tokenEndpoint().toString())
              .jwkSetUri(metadata.jwksUri().toString())
              .issuerUri(metadata.issuer())
              .providerConfigurationMetadata(Map.of(METADATA_PROVIDER_ID, providerId))
              .clientName("Google")
              .build();
      case GoogleLoginPreparation.Unavailable(var detail) ->
          throw TaytOauth2ProblemException.serviceUnavailable(detail);
    };
  }
}
