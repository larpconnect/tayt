package org.larpconnect.tayt.api.web;

import com.google.common.base.Splitter;
import com.google.common.base.Throwables;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.api.profile.PronounPresetController;
import org.larpconnect.tayt.api.studio.StudioController;
import org.larpconnect.tayt.api.studio.StudioInviteController;
import org.larpconnect.tayt.api.studio.StudioRequestController;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared RFC 9457 problem response helpers, strict path normalization, and taint-free {@code
 * instance} URI resolution for {@link ApiExceptionHandler}, {@link ApiMutationGuardFilter}, and
 * {@code :server} Spring Security error handlers.
 */
public final class ApiProblemSupport {
  /** Maximum permitted JSON body size in bytes for mutating {@code /api/v1/*} requests. */
  public static final long MAX_MUTATION_BODY_BYTES = 32_768L;

  /** Canonical {@code Cache-Control} directive emitted on all API error responses. */
  public static final String NO_STORE_CACHE_CONTROL = "no-store";

  /** Canonical RFC 9457 default problem type URI ({@code about:blank}). */
  public static final URI ABOUT_BLANK_TYPE = AuthProblemResponse.ABOUT_BLANK_TYPE;

  /** Human-readable detail message emitted for HTTP 413 payload limit rejections. */
  public static final String PAYLOAD_TOO_LARGE_DETAIL =
      "Request payload exceeds the maximum permitted size of 32768 bytes.";

  private static final URI FALLBACK_INSTANCE = URI.create("/api/auth");
  private static final URI V1_FALLBACK_INSTANCE = URI.create("/api/v1");
  private static final String USERS_PREFIX = "/api/v1/users/";
  private static final String PROFILE_SUFFIX = "/profile";
  private static final String COMPLETE_ONBOARDING_SUFFIX = ":completeOnboarding";
  private static final String PRONOUN_PRESET_PREFIX = "/api/v1/pronounPresets/";
  private static final String STUDIOS_PREFIX = "/api/v1/studios/";
  private static final String STUDIO_INVITES_PREFIX = "/api/v1/studioInvites/";
  private static final String REVOKE_SUFFIX = ":revoke";
  private static final String STUDIO_REQUESTS_PREFIX = "/api/v1/studioRequests/";
  private static final String CANCEL_SUFFIX = ":cancel";
  private static final String APPROVE_SUFFIX = ":approve";
  private static final String REJECT_SUFFIX = ":reject";
  private static final String INVALID_PATH_DETAIL = "Invalid request path.";
  private static final Splitter SLASH_SPLITTER = Splitter.on('/');
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private static final ImmutableMap<String, URI> KNOWN_LITERAL_INSTANCES =
      ImmutableMap.<String, URI>builder()
          .put(AuthController.SESSION_PATH, URI.create(AuthController.SESSION_PATH))
          .put(
              AuthCeremonyRoutes.GOOGLE_LOGIN_PATH,
              URI.create(AuthCeremonyRoutes.GOOGLE_LOGIN_PATH))
          .put(
              AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH,
              URI.create(AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH))
          .put(AuthCeremonyRoutes.LOGOUT_PATH, URI.create(AuthCeremonyRoutes.LOGOUT_PATH))
          .put(
              PronounPresetController.PRONOUN_PRESETS_PATH,
              URI.create(PronounPresetController.PRONOUN_PRESETS_PATH))
          .put(StudioController.STUDIOS_PATH, URI.create(StudioController.STUDIOS_PATH))
          .put(
              StudioInviteController.STUDIO_INVITES_PATH,
              URI.create(StudioInviteController.STUDIO_INVITES_PATH))
          .put(
              StudioInviteController.INSPECT_STUDIO_INVITE_PATH,
              URI.create(StudioInviteController.INSPECT_STUDIO_INVITE_PATH))
          .put(
              StudioRequestController.STUDIO_REQUESTS_PATH,
              URI.create(StudioRequestController.STUDIO_REQUESTS_PATH))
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

  /**
   * Normalizes a Servlet request URI relative to context path by stripping matrix parameters,
   * strictly decoding percent-encoded path segments as UTF-8, rejecting forbidden characters or
   * malformed encodings with {@link InvalidRequestPathException}, and resolving unencoded dot
   * segments.
   */
  public static String normalizeGuardPath(HttpServletRequest request) {
    var rawPath = stripContextPath(request);
    if (rawPath.isEmpty()) {
      return "";
    }
    var segments = newSegmentList();
    for (var rawSegment : SLASH_SPLITTER.split(rawPath)) {
      appendNormalizedSegment(segments, stripMatrixParameters(rawSegment));
    }
    return "/" + String.join("/", segments);
  }

  /** Resolves a taint-free RFC 9457 {@code instance} URI from the request path. */
  public static URI resolveSafeInstance(HttpServletRequest request) {
    var rawPath = stripContextPath(request);
    if (rawPath.isEmpty()) {
      return FALLBACK_INSTANCE;
    }
    var path = resolvePathForInstance(request, rawPath);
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

  /** Writes a closed RFC 9457 {@code application/problem+json} response with {@code no-store}. */
  public static void writeProblemResponse(
      HttpServletResponse response, HttpStatus status, String detail, URI instance)
      throws IOException {
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE_CACHE_CONTROL);
    var payload =
        new AuthProblemResponse(
            ABOUT_BLANK_TYPE, status.getReasonPhrase(), status.value(), detail, instance);
    jsonMapper.writeValue(response.getOutputStream(), payload);
  }

  /** Returns all non-null values sent for {@code headerName} in request order. */
  public static ImmutableList<String> extractHeaderValues(
      HttpServletRequest request, String headerName) {
    @Nullable Enumeration<String> values = request.getHeaders(headerName);
    if (values == null || !values.hasMoreElements()) {
      return ImmutableList.of();
    }
    var builder = ImmutableList.<String>builder();
    while (values.hasMoreElements()) {
      @Nullable String value = values.nextElement();
      if (value != null) {
        builder.add(value);
      }
    }
    return builder.build();
  }

  static boolean hasPayloadTooLargeCause(@Nullable Throwable throwable) {
    if (throwable == null) {
      return false;
    }
    for (var current : Throwables.getCausalChain(throwable)) {
      if (current instanceof PayloadTooLargeException) {
        return true;
      }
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

  private static String resolvePathForInstance(HttpServletRequest request, String rawPath) {
    if (rawPath.indexOf('%') < 0) {
      return rawPath;
    }
    try {
      return normalizeGuardPath(request);
    } catch (InvalidRequestPathException ex) {
      return rawPath;
    }
  }

  private static void appendNormalizedSegment(List<String> segments, String clean) {
    if (clean.indexOf('%') < 0) {
      if (clean.indexOf('\\') >= 0 || ControlCharacters.containsControlChar(clean)) {
        throw InvalidRequestPathException.create(INVALID_PATH_DETAIL);
      }
      applyPathSegment(segments, clean);
      return;
    }
    var decoded = decodePercentEncodedSegment(clean);
    validateDecodedSegment(decoded);
    segments.add(decoded);
  }

  private static String decodePercentEncodedSegment(String segment) {
    var output = newByteBuffer(segment.length());
    var literalStart = 0;
    var index = 0;
    while (index < segment.length()) {
      if (segment.charAt(index) != '%') {
        index++;
        continue;
      }
      flushLiteralSpan(output, segment, literalStart, index);
      output.write(decodePercentTriplet(segment, index));
      index += 3;
      literalStart = index;
    }
    flushLiteralSpan(output, segment, literalStart, segment.length());
    return decodeUtf8Strict(output.toByteArray());
  }

  private static void flushLiteralSpan(
      ByteArrayOutputStream output, String segment, int start, int end) {
    if (end > start) {
      var literalBytes = segment.substring(start, end).getBytes(StandardCharsets.UTF_8);
      output.write(literalBytes, 0, literalBytes.length);
    }
  }

  private static int decodePercentTriplet(String segment, int percentIndex) {
    if (percentIndex + 2 >= segment.length()) {
      throw InvalidRequestPathException.create(INVALID_PATH_DETAIL);
    }
    var high = hexValue(segment.charAt(percentIndex + 1));
    var low = hexValue(segment.charAt(percentIndex + 2));
    if (high < 0 || low < 0) {
      throw InvalidRequestPathException.create(INVALID_PATH_DETAIL);
    }
    return (high << 4) | low;
  }

  private static int hexValue(char ch) {
    if (ch >= '0' && ch <= '9') {
      return ch - '0';
    }
    if (ch >= 'a' && ch <= 'f') {
      return ch - 'a' + 10;
    }
    if (ch >= 'A' && ch <= 'F') {
      return ch - 'A' + 10;
    }
    return -1;
  }

  private static String decodeUtf8Strict(byte[] bytes) {
    try {
      return newStrictUtf8Decoder().decode(ByteBuffer.wrap(bytes)).toString();
    } catch (CharacterCodingException ex) {
      throw InvalidRequestPathException.create(INVALID_PATH_DETAIL);
    }
  }

  private static void validateDecodedSegment(String decoded) {
    if (decoded.indexOf('/') >= 0
        || decoded.indexOf('\\') >= 0
        || decoded.indexOf(';') >= 0
        || ControlCharacters.containsControlChar(decoded)
        || ".".equals(decoded)
        || "..".equals(decoded)) {
      throw InvalidRequestPathException.create(INVALID_PATH_DETAIL);
    }
  }

  private static CharsetDecoder newStrictUtf8Decoder() {
    return StandardCharsets.UTF_8
        .newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT);
  }

  private static ByteArrayOutputStream newByteBuffer(int initialCapacity) {
    return new ByteArrayOutputStream(initialCapacity);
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
    if (path.startsWith(STUDIOS_PREFIX)) {
      return tryResolveCanonicalStudioInstance(path);
    }
    if (path.startsWith(STUDIO_INVITES_PREFIX)) {
      return tryResolveCanonicalStudioInviteInstance(path);
    }
    if (path.startsWith(STUDIO_REQUESTS_PREFIX)) {
      return tryResolveCanonicalStudioRequestInstance(path);
    }
    return null;
  }

  private static @Nullable URI tryResolveCanonicalStudioInviteInstance(String path) {
    if (!path.endsWith(REVOKE_SUFFIX)) {
      return null;
    }
    var rawInviteId =
        path.substring(STUDIO_INVITES_PREFIX.length(), path.length() - REVOKE_SUFFIX.length());
    if (UUID_V7_PATTERN.matcher(rawInviteId).matches()) {
      var inviteId = StudioInviteId.parse(rawInviteId);
      return URI.create(STUDIO_INVITES_PREFIX + inviteId.value() + REVOKE_SUFFIX);
    }
    return null;
  }

  private static @Nullable URI tryResolveCanonicalStudioRequestInstance(String path) {
    var suffix = matchingStudioRequestActionSuffix(path);
    if (suffix == null) {
      return null;
    }
    var rawRequestId =
        path.substring(STUDIO_REQUESTS_PREFIX.length(), path.length() - suffix.length());
    if (UUID_V7_PATTERN.matcher(rawRequestId).matches()) {
      var requestId = StudioRequestId.parse(rawRequestId);
      return URI.create(STUDIO_REQUESTS_PREFIX + requestId.value() + suffix);
    }
    return null;
  }

  private static @Nullable String matchingStudioRequestActionSuffix(String path) {
    if (path.endsWith(CANCEL_SUFFIX)) {
      return CANCEL_SUFFIX;
    }
    if (path.endsWith(APPROVE_SUFFIX)) {
      return APPROVE_SUFFIX;
    }
    if (path.endsWith(REJECT_SUFFIX)) {
      return REJECT_SUFFIX;
    }
    return null;
  }

  private static @Nullable URI tryResolveCanonicalStudioInstance(String path) {
    var rawStudio = path.substring(STUDIOS_PREFIX.length());
    if (UUID_V4_PATTERN.matcher(rawStudio).matches()) {
      var publicId = PublicStudioId.parse(rawStudio);
      return URI.create(STUDIOS_PREFIX + publicId.value());
    }
    var alias = StudioAlias.tryParse(rawStudio);
    if (alias.isPresent()) {
      return URI.create(STUDIOS_PREFIX + alias.orElseThrow().value());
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
