package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkState;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

final class ServingStackHealthPolling {

  private static final Duration POLL_INTERVAL = Duration.ofMillis(200);

  private ServingStackHealthPolling() {}

  static HttpProbeResponse pollForStatus(
      String targetDescription,
      Supplier<HttpProbeResponse> probe,
      int expectedStatus,
      Duration timeout) {
    var deadline = Instant.now().plus(timeout);
    @Nullable HttpProbeResponse lastResponse = null;
    @Nullable RuntimeException lastError = null;
    while (Instant.now().isBefore(deadline)) {
      try {
        var response = probe.get();
        if (response.statusCode() == expectedStatus) {
          return response;
        }
        lastResponse = response;
        lastError = null;
      } catch (IllegalStateException ex) {
        lastError = ex;
      }
      sleepPollingInterval();
    }
    var diagnostics =
        lastResponse != null
            ? "last status=" + lastResponse.statusCode() + ", body=" + lastResponse.body()
            : "last error=" + (lastError != null ? lastError.getMessage() : "none");
    var prefix = "Timed out waiting for " + targetDescription + " status " + expectedStatus;
    var message = prefix + " (" + diagnostics + ")";
    if (lastResponse == null && lastError != null) {
      throw new AssertionError(message, lastError);
    }
    throw new AssertionError(message);
  }

  static void verifyHealthyStatus(HttpProbeResponse response) {
    var status = OpenApiContractValidator.extractJsonStringField(response.body(), "status");
    checkState(
        Optional.of("UP").equals(status),
        "Serving stack failed to return UP after baseline restoration: %s",
        response.body());
  }

  static void sleepPollingInterval() {
    try {
      Thread.sleep(POLL_INTERVAL);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while polling serving stack state", ex);
    }
  }
}
