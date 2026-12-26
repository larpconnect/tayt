package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.RemoteKeySourceException;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

final class OidcValidationUnitTest {
  private static final URI HTTPS_ISSUER = URI.create("https://accounts.google.com");
  private static final URI HTTP_ISSUER = URI.create("http://oidc-stub:9000");

  @Test
  void discoveryValidateDocument_httpsIssuerWithHttpsEndpoints_succeeds() {
    var doc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "https://accounts.google.com",
            "https://accounts.google.com/o/oauth2/v2/auth",
            "https://oauth2.googleapis.com/token",
            "https://www.googleapis.com/oauth2/v3/certs");

    var result = DefaultOidcDiscoveryClient.validateDocument(HTTPS_ISSUER, doc);

    assertThat(result).isInstanceOf(OidcDiscoveryResult.Found.class);
  }

  @Test
  void discoveryValidateDocument_httpsIssuerWithHttpAuthorizationEndpoint_fails() {
    var doc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "https://accounts.google.com",
            "http://accounts.google.com/o/oauth2/v2/auth",
            "https://oauth2.googleapis.com/token",
            "https://www.googleapis.com/oauth2/v3/certs");

    var result = DefaultOidcDiscoveryClient.validateDocument(HTTPS_ISSUER, doc);

    assertThat(result).isInstanceOf(OidcDiscoveryResult.Failed.class);
  }

  @Test
  void discoveryValidateDocument_httpsIssuerWithHttpTokenEndpoint_fails() {
    var doc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "https://accounts.google.com",
            "https://accounts.google.com/o/oauth2/v2/auth",
            "http://oauth2.googleapis.com/token",
            "https://www.googleapis.com/oauth2/v3/certs");

    var result = DefaultOidcDiscoveryClient.validateDocument(HTTPS_ISSUER, doc);

    assertThat(result).isInstanceOf(OidcDiscoveryResult.Failed.class);
  }

  @Test
  void discoveryValidateDocument_httpsIssuerWithHttpJwksUri_fails() {
    var doc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "https://accounts.google.com",
            "https://accounts.google.com/o/oauth2/v2/auth",
            "https://oauth2.googleapis.com/token",
            "http://www.googleapis.com/oauth2/v3/certs");

    var result = DefaultOidcDiscoveryClient.validateDocument(HTTPS_ISSUER, doc);

    assertThat(result).isInstanceOf(OidcDiscoveryResult.Failed.class);
  }

  @Test
  void discoveryValidateDocument_httpIssuerWithHttpEndpoints_succeeds() {
    var doc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "http://oidc-stub:9000",
            "http://oidc-stub:9000/authorize",
            "http://oidc-stub:9000/token",
            "http://oidc-stub:9000/jwks");

    var result = DefaultOidcDiscoveryClient.validateDocument(HTTP_ISSUER, doc);

    assertThat(result).isInstanceOf(OidcDiscoveryResult.Found.class);
  }

  @Test
  void discoveryValidateDocument_endpointWithUserInfoOrFragment_fails() {
    var userInfoDoc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "https://accounts.google.com",
            "https://user@accounts.google.com/o/oauth2/v2/auth",
            "https://oauth2.googleapis.com/token",
            "https://www.googleapis.com/oauth2/v3/certs");
    var fragmentDoc =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            "https://accounts.google.com",
            "https://accounts.google.com/o/oauth2/v2/auth#frag",
            "https://oauth2.googleapis.com/token",
            "https://www.googleapis.com/oauth2/v3/certs");

    assertThat(DefaultOidcDiscoveryClient.validateDocument(HTTPS_ISSUER, userInfoDoc))
        .isInstanceOf(OidcDiscoveryResult.Failed.class);
    assertThat(DefaultOidcDiscoveryClient.validateDocument(HTTPS_ISSUER, fragmentDoc))
        .isInstanceOf(OidcDiscoveryResult.Failed.class);
  }

  @Test
  void isRemoteJwksFailure_identifiesRemoteKeySourceAndNetworkErrorsOnly() {
    assertThat(
            DefaultOidcIdTokenVerifier.isRemoteJwksFailure(
                new JwtException("wrap", new RemoteKeySourceException("down", null))))
        .isTrue();
    assertThat(
            DefaultOidcIdTokenVerifier.isRemoteJwksFailure(
                new JwtException("wrap", new ResourceAccessException("timeout"))))
        .isTrue();
    assertThat(
            DefaultOidcIdTokenVerifier.isRemoteJwksFailure(
                new JwtException(
                    "wrap", new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE))))
        .isTrue();
    assertThat(
            DefaultOidcIdTokenVerifier.isRemoteJwksFailure(
                new JwtException("wrap", new IOException("eof"))))
        .isTrue();
    assertThat(DefaultOidcIdTokenVerifier.isRemoteJwksFailure(new JwtException("bad signature")))
        .isFalse();
  }

  @Test
  void validateAuthorizedParty_nullAudienceWithoutAzp_succeedsForAzpCheck() {
    var now = Instant.parse("2026-12-25T12:00:00Z");
    var jwt =
        new Jwt("token", now, now.plusSeconds(300), Map.of("alg", "RS256"), Map.of("sub", "sub-1"));

    var result = DefaultOidcIdTokenVerifier.validateAuthorizedParty(jwt, "client-id");

    assertThat(result.hasErrors()).isFalse();
  }
}
