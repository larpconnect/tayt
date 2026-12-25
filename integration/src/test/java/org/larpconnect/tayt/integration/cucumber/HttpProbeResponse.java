package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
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
    ImmutableMap<String, ImmutableList<String>> headers) {

  String normalizedMediaType() {
    return OpenApiContractValidator.normalizeMediaType(contentType).orElse("");
  }

  @Nullable String header(String name) {
    var values = headers.get(name.toLowerCase(Locale.ROOT));
    return values == null || values.isEmpty() ? null : values.getFirst();
  }

  ImmutableList<String> headerValues(String name) {
    var values = headers.get(name.toLowerCase(Locale.ROOT));
    return values == null ? ImmutableList.of() : values;
  }
}
