package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

@Immutable
record HttpProbeResponse(
    String method,
    String path,
    int statusCode,
    @Nullable String contentType,
    String body,
    ImmutableMap<String, String> headers) {

  String normalizedMediaType() {
    return OpenApiContractValidator.normalizeMediaType(contentType).orElse("");
  }

  @Nullable String header(String name) {
    return headers.get(name.toLowerCase(Locale.ROOT));
  }
}
