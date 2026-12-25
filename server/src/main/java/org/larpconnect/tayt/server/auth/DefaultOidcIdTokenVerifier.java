package org.larpconnect.tayt.server.auth;

import static java.util.Objects.requireNonNull;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.ResourceRetriever;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Default {@link OidcIdTokenVerifier} lazily constructing cached {@link NimbusJwtDecoder} instances
 * per {@code jwks_uri} using {@code RS256} and a timeout-bounded {@link RestClient} JWKS fetcher.
 */
final class DefaultOidcIdTokenVerifier implements OidcIdTokenVerifier {
  private static final long MAX_DECODER_CACHE_ENTRIES = 16L;
  private static final String AZP_CLAIM = "azp";
  private static final OAuth2Error INVALID_AZP_ERROR =
      new OAuth2Error(
          OAuth2ErrorCodes.INVALID_TOKEN,
          "The azp claim is missing or does not match the configured client_id",
          null);

  private final Logger logger = LoggerFactory.getLogger(DefaultOidcIdTokenVerifier.class);
  private final GoogleOidcSettings settings;
  private final ResourceRetriever resourceRetriever;
  private final Clock clock;
  private final Cache<URI, JwtDecoder> decoders;

  private DefaultOidcIdTokenVerifier(
      GoogleOidcSettings settings,
      ResourceRetriever resourceRetriever,
      Clock clock,
      Cache<URI, JwtDecoder> decoders) {
    this.settings = settings;
    this.resourceRetriever = resourceRetriever;
    this.clock = clock;
    this.decoders = decoders;
  }

  static DefaultOidcIdTokenVerifier create(
      GoogleOidcSettings settings, RestClient restClient, Clock clock) {
    var retriever = OidcHttpClientFactory.createResourceRetriever(restClient);
    return createWithCache(settings, retriever, clock, createDecoderCache());
  }

  private static DefaultOidcIdTokenVerifier createWithCache(
      GoogleOidcSettings settings,
      ResourceRetriever resourceRetriever,
      Clock clock,
      Cache<URI, JwtDecoder> decoders) {
    return new DefaultOidcIdTokenVerifier(settings, resourceRetriever, clock, decoders);
  }

  private static Cache<URI, JwtDecoder> createDecoderCache() {
    return Caffeine.newBuilder().maximumSize(MAX_DECODER_CACHE_ENTRIES).build();
  }

  @Override
  public IdTokenVerificationResult verify(String idToken, URI jwksUri, String expectedNonce) {
    try {
      var decoder = resolveDecoder(jwksUri);
      var jwt = decoder.decode(idToken);
      return OidcClaimsValidator.validateAndExtract(jwt, expectedNonce);
    } catch (JwtException | IllegalArgumentException ex) {
      if (isRemoteJwksFailure(ex)) {
        logger.warn("OIDC JWKS retrieval failed: {}", ex.getMessage());
        return new IdTokenVerificationResult.Unavailable(
            "OIDC identity verification keys are currently unavailable");
      }
      logger.warn("OIDC ID token verification failed: {}", ex.getMessage());
      return new IdTokenVerificationResult.Rejected("Invalid or unverified OIDC ID token");
    }
  }

  private JwtDecoder resolveDecoder(URI jwksUri) {
    return requireNonNull(decoders.get(jwksUri, this::buildDecoder));
  }

  private JwtDecoder buildDecoder(URI jwksUri) {
    var jwkSource = buildJwkSource(jwksUri);
    var decoder =
        NimbusJwtDecoder.withJwkSource(jwkSource).jwsAlgorithm(SignatureAlgorithm.RS256).build();
    decoder.setJwtValidator(buildJwtValidator());
    return decoder;
  }

  private JWKSource<SecurityContext> buildJwkSource(URI jwksUri) {
    GoogleOidcSettings.validateAbsoluteHttpUri("jwksUri", jwksUri);
    try {
      return JWKSourceBuilder.create(jwksUri.toURL(), resourceRetriever).build();
    } catch (MalformedURLException ex) {
      throw new IllegalArgumentException("Invalid JWKS URI: " + jwksUri, ex);
    }
  }

  private OAuth2TokenValidator<Jwt> buildJwtValidator() {
    var timestampValidator = createTimestampValidator();
    timestampValidator.setClock(clock);
    timestampValidator.setAllowEmptyExpiryClaim(false);
    var issuerValidator = createIssuerValidator(settings.issuerUriString());
    var audienceValidator = createAudienceValidator(settings.clientId());
    OAuth2TokenValidator<Jwt> authorizedPartyValidator =
        jwt -> validateAuthorizedParty(jwt, settings.clientId());
    return createDelegatingValidator(
        timestampValidator, issuerValidator, audienceValidator, authorizedPartyValidator);
  }

  static OAuth2TokenValidatorResult validateAuthorizedParty(Jwt jwt, String expectedClientId) {
    var rawAzp = jwt.getClaims().get(AZP_CLAIM);
    if (rawAzp != null) {
      return expectedClientId.equals(rawAzp)
          ? OAuth2TokenValidatorResult.success()
          : OAuth2TokenValidatorResult.failure(INVALID_AZP_ERROR);
    }
    var audiences = jwt.getAudience();
    if (audiences != null && audiences.size() > 1) {
      return OAuth2TokenValidatorResult.failure(INVALID_AZP_ERROR);
    }
    return OAuth2TokenValidatorResult.success();
  }

  static boolean isRemoteJwksFailure(Throwable throwable) {
    @Nullable Throwable current = throwable;
    while (current != null) {
      if (isRemoteJwksExceptionType(current)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private static boolean isRemoteJwksExceptionType(Throwable ex) {
    return ex instanceof RemoteKeySourceException
        || ex instanceof ResourceAccessException
        || ex instanceof RestClientException
        || ex instanceof IOException;
  }

  private static JwtTimestampValidator createTimestampValidator() {
    return new JwtTimestampValidator();
  }

  private static JwtIssuerValidator createIssuerValidator(String expectedIssuer) {
    return new JwtIssuerValidator(expectedIssuer);
  }

  private static JwtClaimValidator<@Nullable List<String>> createAudienceValidator(
      String expectedAudience) {
    return new JwtClaimValidator<>(
        "aud", audiences -> audiences != null && audiences.contains(expectedAudience));
  }

  private static OAuth2TokenValidator<Jwt> createDelegatingValidator(
      OAuth2TokenValidator<Jwt> timestampValidator,
      OAuth2TokenValidator<Jwt> issuerValidator,
      OAuth2TokenValidator<Jwt> audienceValidator,
      OAuth2TokenValidator<Jwt> authorizedPartyValidator) {
    return new DelegatingOAuth2TokenValidator<>(
        timestampValidator, issuerValidator, audienceValidator, authorizedPartyValidator);
  }
}
