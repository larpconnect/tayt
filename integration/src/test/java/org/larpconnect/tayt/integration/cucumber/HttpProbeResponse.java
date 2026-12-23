package org.larpconnect.tayt.integration.cucumber;

import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

@Immutable
record HttpProbeResponse(
    String method, String path, int statusCode, @Nullable String contentType, String body) {

  String normalizedMediaType() {
    return OpenApiContractValidator.normalizeMediaType(contentType).orElse("");
  }
}
