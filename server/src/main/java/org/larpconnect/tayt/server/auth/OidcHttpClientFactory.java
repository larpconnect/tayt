package org.larpconnect.tayt.server.auth;

import com.nimbusds.jose.util.Resource;
import com.nimbusds.jose.util.ResourceRetriever;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Factory creating timeout-bounded Spring {@link RestClient} instances and Nimbus {@link
 * ResourceRetriever} adapters backed by JDK {@link HttpClient}.
 */
final class OidcHttpClientFactory {
  private static final MediaType JWK_SET_MEDIA_TYPE =
      MediaType.parseMediaType("application/jwk-set+json");

  private OidcHttpClientFactory() {}

  /**
   * Creates a {@link RestClient} enforcing explicit connect and read timeouts without using {@code
   * RestTemplate}.
   */
  static RestClient createRestClient(Duration connectTimeout, Duration readTimeout) {
    var httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
    var requestFactory = createRequestFactory(httpClient);
    requestFactory.setReadTimeout(readTimeout);
    return RestClient.builder().requestFactory(requestFactory).build();
  }

  /** Creates a Nimbus {@link ResourceRetriever} backed by the given timeout-bounded client. */
  static ResourceRetriever createResourceRetriever(RestClient restClient) {
    return RestClientResourceRetriever.create(restClient);
  }

  private static JdkClientHttpRequestFactory createRequestFactory(HttpClient httpClient) {
    return new JdkClientHttpRequestFactory(httpClient);
  }

  private static final class RestClientResourceRetriever implements ResourceRetriever {
    private final RestClient restClient;

    private RestClientResourceRetriever(RestClient restClient) {
      this.restClient = restClient;
    }

    private static RestClientResourceRetriever create(RestClient restClient) {
      return new RestClientResourceRetriever(restClient);
    }

    @Override
    public Resource retrieveResource(URL url) throws IOException {
      try {
        var uri = url.toURI();
        var response =
            restClient
                .get()
                .uri(uri)
                .accept(MediaType.APPLICATION_JSON, JWK_SET_MEDIA_TYPE)
                .retrieve()
                .toEntity(String.class);
        var body = response.getBody();
        if (body == null || body.isBlank()) {
          throw new IOException("JWKS endpoint returned an empty response body");
        }
        var mediaType = response.getHeaders().getContentType();
        var contentType =
            mediaType == null ? MediaType.APPLICATION_JSON_VALUE : mediaType.toString();
        return createResource(body, contentType);
      } catch (URISyntaxException | RestClientException ex) {
        throw new IOException("Failed to fetch remote JWKS resource", ex);
      }
    }

    private static Resource createResource(String content, String contentType) {
      return new Resource(content, contentType);
    }
  }
}
