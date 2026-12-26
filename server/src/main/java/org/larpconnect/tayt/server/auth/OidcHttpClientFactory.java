package org.larpconnect.tayt.server.auth;

import com.nimbusds.jose.util.Resource;
import com.nimbusds.jose.util.ResourceRetriever;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.FilteredHostException;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.boot.http.client.InetAddressFilter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Factory creating timeout-bounded, redirect-disabled, response-size-capped Spring {@link
 * RestClient} instances with optional {@link InetAddressFilter} SSRF guardrails and Nimbus {@link
 * ResourceRetriever} adapters.
 */
final class OidcHttpClientFactory {
  /** Default maximum outbound OIDC HTTP response payload size (256 KiB). */
  static final int DEFAULT_MAX_RESPONSE_BYTES = 262_144;

  private static final MediaType JWK_SET_MEDIA_TYPE =
      MediaType.parseMediaType("application/jwk-set+json");
  private static final String OVERSIZE_MESSAGE =
      "Outbound OIDC response exceeded maximum allowed size";

  private OidcHttpClientFactory() {}

  /** Returns {@code true} when {@code issuerUri} uses {@code https://} and needs SSRF filtering. */
  static boolean shouldEnforceExternalAddresses(URI issuerUri) {
    return "https".equalsIgnoreCase(issuerUri.getScheme());
  }

  /** Creates a hardened {@link RestClient} configured from {@link GoogleOidcSettings}. */
  static RestClient createRestClient(GoogleOidcSettings settings) {
    return createRestClient(
        settings.httpConnectTimeout(),
        settings.httpReadTimeout(),
        shouldEnforceExternalAddresses(settings.issuerUri()),
        DEFAULT_MAX_RESPONSE_BYTES);
  }

  /**
   * Creates an isolated {@link RestClient} enforcing explicit connect/read timeouts, {@link
   * HttpRedirects#DONT_FOLLOW}, optional {@link InetAddressFilter#externalAddresses()}, and a
   * response body byte limit without propagating caller trace headers to external identity
   * providers.
   */
  static RestClient createRestClient(
      Duration connectTimeout,
      Duration readTimeout,
      boolean enforceExternalAddresses,
      int maxResponseBytes) {
    if (maxResponseBytes <= 0) {
      throw new IllegalArgumentException("maxResponseBytes must be positive: " + maxResponseBytes);
    }
    var clientSettings =
        HttpClientSettings.defaults()
            .withConnectTimeout(connectTimeout)
            .withReadTimeout(readTimeout)
            .withRedirects(HttpRedirects.DONT_FOLLOW);
    if (enforceExternalAddresses) {
      clientSettings = clientSettings.withInetAddressFilter(InetAddressFilter.externalAddresses());
    }
    var requestFactory = ClientHttpRequestFactoryBuilder.jdk().build(clientSettings);
    return RestClient.builder()
        .requestFactory(requestFactory)
        .requestInterceptor(sizeLimitingInterceptor(maxResponseBytes))
        .build();
  }

  /** Creates a Nimbus {@link ResourceRetriever} backed by the given hardened client. */
  static ResourceRetriever createResourceRetriever(RestClient restClient) {
    return RestClientResourceRetriever.create(restClient);
  }

  /** Builds a {@link RestClientResponseException} for unexpected non-2xx outbound OIDC statuses. */
  static RestClientResponseException unexpectedStatusException(
      String operation, ClientHttpResponse response) throws IOException {
    var statusCode = response.getStatusCode();
    return createUnexpectedStatusException(
        operation + " returned unexpected HTTP " + statusCode.value(),
        statusCode,
        response.getStatusText(),
        response.getHeaders());
  }

  private static RestClientResponseException createUnexpectedStatusException(
      String message, HttpStatusCode statusCode, String statusText, HttpHeaders headers) {
    return new RestClientResponseException(
        message, statusCode, statusText, headers, new byte[0], StandardCharsets.UTF_8);
  }

  private static ClientHttpRequestInterceptor sizeLimitingInterceptor(int maxResponseBytes) {
    return (request, body, execution) -> {
      var response = execution.execute(request, body);
      var contentLength = response.getHeaders().getContentLength();
      if (contentLength > maxResponseBytes) {
        response.close();
        throw new IOException(OVERSIZE_MESSAGE);
      }
      return BoundedClientHttpResponse.create(response, maxResponseBytes);
    };
  }

  static final class BoundedClientHttpResponse implements ClientHttpResponse {
    private final ClientHttpResponse delegate;
    private final int maxBytes;
    private @Nullable BoundedInputStream boundedBody;

    private BoundedClientHttpResponse(ClientHttpResponse delegate, int maxBytes) {
      this.delegate = delegate;
      this.maxBytes = maxBytes;
    }

    static BoundedClientHttpResponse create(ClientHttpResponse delegate, int maxBytes) {
      return new BoundedClientHttpResponse(delegate, maxBytes);
    }

    @Override
    public HttpStatusCode getStatusCode() throws IOException {
      return delegate.getStatusCode();
    }

    @Override
    public String getStatusText() throws IOException {
      return delegate.getStatusText();
    }

    @Override
    public void close() {
      delegate.close();
    }

    @Override
    public InputStream getBody() throws IOException {
      var body = boundedBody;
      if (body == null) {
        body = BoundedInputStream.create(delegate.getBody(), maxBytes);
        boundedBody = body;
      }
      return body;
    }

    @Override
    public HttpHeaders getHeaders() {
      return delegate.getHeaders();
    }
  }

  static final class BoundedInputStream extends FilterInputStream {
    private final int maxBytes;
    private long bytesRead;

    private BoundedInputStream(InputStream delegate, int maxBytes) {
      super(delegate);
      this.maxBytes = maxBytes;
    }

    static BoundedInputStream create(InputStream delegate, int maxBytes) {
      return new BoundedInputStream(delegate, maxBytes);
    }

    @Override
    public int read() throws IOException {
      var value = super.read();
      if (value != -1) {
        recordBytes(1L);
      }
      return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      var remaining = Math.max(0L, maxBytes - bytesRead);
      var cappedLength = (int) Math.min(length, remaining + 1L);
      var count = super.read(buffer, offset, cappedLength);
      if (count > 0) {
        recordBytes(count);
      }
      return count;
    }

    @Override
    public long skip(long n) throws IOException {
      if (n <= 0L) {
        return 0L;
      }
      var remaining = Math.max(0L, maxBytes - bytesRead);
      var capped = Math.min(n, remaining + 1L);
      var skipped = super.skip(capped);
      if (skipped > 0L) {
        recordBytes(skipped);
      }
      return skipped;
    }

    private void recordBytes(long delta) throws IOException {
      bytesRead += delta;
      if (bytesRead > maxBytes) {
        throw new IOException(OVERSIZE_MESSAGE);
      }
    }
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
                .onStatus(
                    status -> !status.is2xxSuccessful(),
                    (request, res) -> {
                      throw unexpectedStatusException("JWKS retrieval", res);
                    })
                .toEntity(String.class);
        var body = response.getBody();
        if (body == null || body.isBlank()) {
          throw new IOException("JWKS endpoint returned an empty response body");
        }
        var mediaType = response.getHeaders().getContentType();
        var contentType =
            mediaType == null ? MediaType.APPLICATION_JSON_VALUE : mediaType.toString();
        return createResource(body, contentType);
      } catch (URISyntaxException | RestClientException | FilteredHostException ex) {
        throw new IOException("Failed to fetch remote JWKS resource", ex);
      }
    }

    private static Resource createResource(String content, String contentType) {
      return new Resource(content, contentType);
    }
  }
}
