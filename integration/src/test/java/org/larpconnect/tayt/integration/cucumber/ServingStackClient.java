package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableMap;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

final class ServingStackClient implements AutoCloseable {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
  private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(30);

  private final HttpClient httpClient;
  private final String baseUrl;

  private ServingStackClient(HttpClient httpClient, String baseUrl) {
    this.httpClient = httpClient;
    this.baseUrl = baseUrl;
  }

  static ServingStackClient forEndpoint(String host, int port) {
    var httpClient = createHttpClient();
    return create(httpClient, "http://" + host + ":" + port);
  }

  private static ServingStackClient create(HttpClient httpClient, String baseUrl) {
    return new ServingStackClient(httpClient, baseUrl);
  }

  HttpProbeResponse send(String method, String path) {
    return sendWithHeaders(method, path, ImmutableMap.of());
  }

  HttpProbeResponse sendWithHeaders(
      String method, String path, ImmutableMap<String, String> requestHeaders) {
    return executeRequest(
        method, path, HttpRequest.BodyPublishers.noBody(), toMultimap(requestHeaders));
  }

  HttpProbeResponse sendWithBody(
      String method,
      String path,
      String contentType,
      String body,
      ImmutableMap<String, String> requestHeaders) {
    var headersWithContentType =
        ImmutableMap.<String, String>builder()
            .put("Content-Type", contentType)
            .putAll(requestHeaders)
            .buildKeepingLast();
    return executeRequest(
        method,
        path,
        HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8),
        toMultimap(headersWithContentType));
  }

  HttpProbeResponse sendWithJsonBody(
      String method, String path, String jsonBody, ImmutableMap<String, String> requestHeaders) {
    return sendWithBody(method, path, "application/json", jsonBody, requestHeaders);
  }

  HttpProbeResponse sendWithJsonBodyAndMultiHeaders(
      String method,
      String path,
      String jsonBody,
      ImmutableListMultimap<String, String> requestHeaders) {
    var headersBuilder = ImmutableListMultimap.<String, String>builder();
    if (!requestHeaders.containsKey("Content-Type")) {
      headersBuilder.put("Content-Type", "application/json");
    }
    headersBuilder.putAll(requestHeaders);
    return executeRequest(
        method,
        path,
        HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8),
        headersBuilder.build());
  }

  private HttpProbeResponse executeRequest(
      String method,
      String path,
      HttpRequest.BodyPublisher bodyPublisher,
      ImmutableListMultimap<String, String> requestHeaders) {
    var builder =
        HttpRequest.newBuilder()
            .uri(URI.create(baseUrl + normalizePath(path)))
            .timeout(REQUEST_TIMEOUT)
            .method(method, bodyPublisher);
    for (var entry : requestHeaders.entries()) {
      builder.header(entry.getKey(), entry.getValue());
    }
    var request = builder.build();
    try {
      var response =
          httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      var headers = extractHeaders(response.headers());
      var contentTypes = headers.get("content-type");
      @Nullable String contentType =
          contentTypes == null || contentTypes.isEmpty() ? null : contentTypes.getFirst();
      return new HttpProbeResponse(
          method, path, response.statusCode(), contentType, response.body(), headers);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while sending " + method + " " + path, ex);
    } catch (IOException ex) {
      throw new IllegalStateException("HTTP request failed for " + method + " " + path, ex);
    }
  }

  private static ImmutableListMultimap<String, String> toMultimap(
      ImmutableMap<String, String> headers) {
    var builder = ImmutableListMultimap.<String, String>builder();
    for (var entry : headers.entrySet()) {
      builder.put(entry);
    }
    return builder.build();
  }

  private static ImmutableMap<String, ImmutableList<String>> extractHeaders(
      HttpHeaders httpHeaders) {
    var builder = ImmutableMap.<String, ImmutableList<String>>builder();
    for (var entry : httpHeaders.map().entrySet()) {
      var values = entry.getValue();
      if (!values.isEmpty()) {
        builder.put(entry.getKey().toLowerCase(Locale.ROOT), ImmutableList.copyOf(values));
      }
    }
    return builder.buildKeepingLast();
  }

  ImmutableList<HttpProbeResponse> sendConcurrentGets(String path, int requestCount) {
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var futuresBuilder = ImmutableList.<Future<HttpProbeResponse>>builder();
      for (var index = 0; index < requestCount; index++) {
        futuresBuilder.add(executor.submit(() -> send("GET", path)));
      }
      var futures = futuresBuilder.build();
      var responses = ImmutableList.<HttpProbeResponse>builder();
      for (var future : futures) {
        responses.add(awaitFuture(future, path));
      }
      return responses.build();
    }
  }

  @Override
  public void close() {
    httpClient.close();
  }

  private static HttpProbeResponse awaitFuture(Future<HttpProbeResponse> future, String path) {
    try {
      return future.get(CONCURRENT_RESULT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted awaiting concurrent GET " + path, ex);
    } catch (ExecutionException ex) {
      throw new IllegalStateException(
          "Concurrent GET " + path + " failed", ex.getCause() != null ? ex.getCause() : ex);
    } catch (TimeoutException ex) {
      throw new IllegalStateException("Timed out awaiting concurrent GET " + path, ex);
    }
  }

  private static String normalizePath(String path) {
    return path.startsWith("/") ? path : "/" + path;
  }

  private static HttpClient createHttpClient() {
    return HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(CONNECT_TIMEOUT)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }
}
