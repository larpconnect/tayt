package org.larpconnect.tayt.server.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.http.client.FilteredHostException;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Default {@link GoogleOidcClient} executing form-encoded {@code authorization_code} exchanges via
 * {@link RestClient} and discarding upstream {@code access_token} and {@code refresh_token} fields
 * immediately during JSON deserialization.
 */
final class DefaultGoogleOidcClient implements GoogleOidcClient {
  private static final String GRANT_TYPE_AUTHORIZATION_CODE = "authorization_code";

  private final Logger logger = LoggerFactory.getLogger(DefaultGoogleOidcClient.class);
  private final GoogleOidcSettings settings;
  private final RestClient restClient;

  private DefaultGoogleOidcClient(GoogleOidcSettings settings, RestClient restClient) {
    this.settings = settings;
    this.restClient = restClient;
  }

  static DefaultGoogleOidcClient create(GoogleOidcSettings settings, RestClient restClient) {
    return new DefaultGoogleOidcClient(settings, restClient);
  }

  @Override
  public OidcTokenExchangeResult exchangeAuthorizationCode(
      URI tokenEndpoint, String code, String pkceCodeVerifier, String redirectUri) {
    var formBody = buildFormBody(code, pkceCodeVerifier, redirectUri);
    try {
      var response =
          restClient
              .post()
              .uri(tokenEndpoint)
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .accept(MediaType.APPLICATION_JSON)
              .body(formBody)
              .retrieve()
              .onStatus(
                  status -> !status.is2xxSuccessful() && !status.isError(),
                  (request, res) -> {
                    throw OidcHttpClientFactory.unexpectedStatusException(
                        "OIDC token exchange", res);
                  })
              .body(OidcTokenResponse.class);
      return extractIdToken(response);
    } catch (HttpClientErrorException ex) {
      logger.warn("event=auth.oidc.token_failed status={}", ex.getStatusCode().value());
      return new OidcTokenExchangeResult.Failed("Upstream OIDC token exchange failed");
    } catch (RestClientResponseException ex) {
      logger.warn("event=auth.oidc.token_unavailable status={}", ex.getStatusCode().value());
      return new OidcTokenExchangeResult.Unavailable(
          "Upstream OIDC token endpoint is currently unavailable");
    } catch (RestClientException | FilteredHostException ex) {
      logger.warn("event=auth.oidc.token_unavailable exception={}", ex.getClass().getSimpleName());
      return new OidcTokenExchangeResult.Unavailable(
          "Upstream OIDC token endpoint is currently unavailable");
    }
  }

  private MultiValueMap<String, String> buildFormBody(
      String code, String pkceCodeVerifier, String redirectUri) {
    var body = createFormMap();
    body.add("grant_type", GRANT_TYPE_AUTHORIZATION_CODE);
    body.add("code", code);
    body.add("code_verifier", pkceCodeVerifier);
    body.add("redirect_uri", redirectUri);
    body.add("client_id", settings.clientId());
    body.add("client_secret", settings.clientSecret());
    return body;
  }

  static OidcTokenExchangeResult extractIdToken(@Nullable OidcTokenResponse response) {
    if (response == null) {
      return new OidcTokenExchangeResult.Failed(
          "OIDC token response did not contain a valid id_token");
    }
    var idToken = response.idToken();
    if (idToken == null || idToken.isBlank()) {
      return new OidcTokenExchangeResult.Failed(
          "OIDC token response did not contain a valid id_token");
    }
    return new OidcTokenExchangeResult.Exchanged(idToken.trim());
  }

  private static MultiValueMap<String, String> createFormMap() {
    return new LinkedMultiValueMap<>();
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record OidcTokenResponse(@JsonProperty("id_token") @Nullable String idToken) {}
}
