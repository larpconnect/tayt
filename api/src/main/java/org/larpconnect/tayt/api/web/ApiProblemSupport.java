package org.larpconnect.tayt.api.web;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableMap;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.api.profile.PronounPresetController;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Shared RFC 9457 problem response helpers, path normalization, and taint-free {@code instance} URI
 * resolution for {@link ApiExceptionHandler} and {@link ApiMutationGuardFilter}.
 */
final class ApiProblemSupport {
  static final long MAX_MUTATION_BODY_BYTES = 32_768L;
  static final URI ABOUT_BLANK_TYPE = URI.create("about:blank");
  static final String PAYLOAD_TOO_LARGE_DETAIL =
      "Request payload exceeds the maximum permitted size of 32768 bytes.";

  private static final URI FALLBACK_INSTANCE = URI.create("/api/auth");
  private static final URI V1_FALLBACK_INSTANCE = URI.create("/api/v1");
  private static final String USERS_PREFIX = "/api/v1/users/";
  private static final String PROFILE_SUFFIX = "/profile";
  private static final String COMPLETE_ONBOARDING_SUFFIX = ":completeOnboarding";
  private static final String PRONOUN_PRESET_PREFIX = "/api/v1/pronounPresets/";
  private static final int MAX_CAUSE_DEPTH = 16;
  private static final Splitter SLASH_SPLITTER = Splitter.on('/');

  private static final ImmutableMap<String, URI> KNOWN_LITERAL_INSTANCES =
      ImmutableMap.<String, URI>builder()
          .put(AuthController.SESSION_PATH, URI.create(AuthController.SESSION_PATH))
          .put(AuthController.GOOGLE_LOGIN_PATH, URI.create(AuthController.GOOGLE_LOGIN_PATH))
          .put(AuthController.GOOGLE_CALLBACK_PATH, URI.create(AuthController.GOOGLE_CALLBACK_PATH))
          .put(AuthController.LOGOUT_PATH, URI.create(AuthController.LOGOUT_PATH))
          .put(
              PronounPresetController.PRONOUN_PRESETS_PATH,
              URI.create(PronounPresetController.PRONOUN_PRESETS_PATH))
          .put("/api/v1/users/me/profile", URI.create("/api/v1/users/me/profile"))
          .put(
              "/api/v1/users/me:completeOnboarding",
              URI.create("/api/v1/users/me:completeOnboarding"))
          .buildOrThrow();

  private static final Pattern UUID_V4_PATTERN =
      Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");
  private static final Pattern UUID_V7_PATTERN =
      Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");

  private ApiProblemSupport() {}

  static String normalizeGuardPath(HttpServletRequest request) {
    var rawPath = stripContextPath(request);
    if (rawPath.isEmpty()) {
      return "";
    }
    var segments = newSegmentList();
    for (var rawSegment : SLASH_SPLITTER.split(rawPath)) {
      var clean = stripMatrixParameters(rawSegment);
      applyPathSegment(segments, clean);
    }
    return "/" + String.join("/", segments);
  }

  static URI resolveSafeInstance(HttpServletRequest request) {
    var path = stripContextPath(request);
    if (path.isEmpty()) {
      return FALLBACK_INSTANCE;
    }
    var literal = KNOWN_LITERAL_INSTANCES.get(path);
    if (literal != null) {
      return literal;
    }
    var v1Instance = tryResolveCanonicalV1Instance(path);
    if (v1Instance != null) {
      return v1Instance;
    }
    return path.startsWith("/api/v1/") || "/api/v1".equals(path)
        ? V1_FALLBACK_INSTANCE
        : FALLBACK_INSTANCE;
  }

  static boolean hasPayloadTooLargeCause(@Nullable Throwable throwable) {
    var current = throwable;
    var depth = 0;
    while (current != null && depth < MAX_CAUSE_DEPTH) {
      if (current instanceof PayloadTooLargeException) {
        return true;
      }
      current = current.getCause();
      depth++;
    }
    return false;
  }

  static ResponseEntity<AuthProblemResponse> buildProblemResponse(
      HttpStatusCode statusCode,
      String title,
      String detail,
      URI instance,
      Consumer<HttpHeaders> headerCustomizer) {
    var payload =
        new AuthProblemResponse(ABOUT_BLANK_TYPE, title, statusCode.value(), detail, instance);
    return ResponseEntity.status(statusCode)
        .headers(headerCustomizer)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }

  private static String stripContextPath(HttpServletRequest request) {
    var uri = request.getRequestURI();
    if (uri == null) {
      return "";
    }
    var contextPath = request.getContextPath();
    if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
      return uri.substring(contextPath.length());
    }
    return uri;
  }

  private static String stripMatrixParameters(String segment) {
    var semicolon = segment.indexOf(';');
    return semicolon >= 0 ? segment.substring(0, semicolon) : segment;
  }

  private static void applyPathSegment(List<String> segments, String segment) {
    if (segment.isEmpty() || ".".equals(segment)) {
      return;
    }
    if ("..".equals(segment)) {
      if (!segments.isEmpty()) {
        segments.removeLast();
      }
      return;
    }
    segments.add(segment);
  }

  private static @Nullable URI tryResolveCanonicalV1Instance(String path) {
    if (path.startsWith(USERS_PREFIX)) {
      return tryResolveCanonicalUserInstance(path);
    }
    if (path.startsWith(PRONOUN_PRESET_PREFIX)) {
      var rawPresetId = path.substring(PRONOUN_PRESET_PREFIX.length());
      if (UUID_V7_PATTERN.matcher(rawPresetId).matches()) {
        var presetId = EntityId.parse(rawPresetId);
        return URI.create(PRONOUN_PRESET_PREFIX + presetId.value());
      }
    }
    return null;
  }

  private static @Nullable URI tryResolveCanonicalUserInstance(String path) {
    if (path.endsWith(PROFILE_SUFFIX)) {
      var rawUser = path.substring(USERS_PREFIX.length(), path.length() - PROFILE_SUFFIX.length());
      if (UUID_V4_PATTERN.matcher(rawUser).matches()) {
        var publicId = PublicUserId.parse(rawUser);
        return URI.create(USERS_PREFIX + publicId.value() + PROFILE_SUFFIX);
      }
    } else if (path.endsWith(COMPLETE_ONBOARDING_SUFFIX)) {
      var rawUser =
          path.substring(
              USERS_PREFIX.length(), path.length() - COMPLETE_ONBOARDING_SUFFIX.length());
      if (UUID_V4_PATTERN.matcher(rawUser).matches()) {
        var publicId = PublicUserId.parse(rawUser);
        return URI.create(USERS_PREFIX + publicId.value() + COMPLETE_ONBOARDING_SUFFIX);
      }
    }
    return null;
  }

  private static List<String> newSegmentList() {
    return new ArrayList<>();
  }
}
