package org.larpconnect.tayt.api.auth;

import com.google.common.collect.ImmutableList;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Same-origin mutation protection evaluator shared across cookie-authenticated {@code POST} and
 * {@code PATCH} endpoints ({@code POST /api/auth/logout}, {@code PATCH
 * /api/v1/users/{user}/profile}, and {@code POST /api/v1/users/{user}:completeOnboarding}),
 * emitting constant-reason structured warning logs on rejected requests.
 *
 * <p>Duplicate {@code Origin} or {@code Sec-Fetch-Site} header lines are rejected with HTTP 403.
 * When {@code Sec-Fetch-Site} is present, only {@code same-origin} (case-insensitive) is
 * allow-listed; {@code none}, {@code cross-site}, {@code same-site}, and any other value are
 * rejected with HTTP 403. When {@code Origin} is present, it must strictly match the configured
 * public origin.
 *
 * <p>Requests omitting both {@code Origin} and {@code Sec-Fetch-Site} are temporarily accepted for
 * non-browser CLI and API clients until {@code Origin} enforcement is required prior to 1.0.
 */
public final class SameOriginRequestValidator {
  private static final String ALLOWED_SEC_FETCH_SITE = "same-origin";
  private static final String DUPLICATE_HEADER_DETAIL =
      "Duplicate Origin or Sec-Fetch-Site request headers are forbidden.";
  private static final String DISALLOWED_FETCH_SITE_DETAIL =
      "Cross-site or non-same-origin requests are forbidden.";
  private static final String ORIGIN_MISMATCH_DETAIL =
      "Request Origin header does not match the configured public origin.";

  private final Logger logger = LoggerFactory.getLogger(SameOriginRequestValidator.class);
  private final String expectedOrigin;

  private SameOriginRequestValidator(String expectedOrigin) {
    this.expectedOrigin = expectedOrigin;
  }

  /** Creates a validator bound to {@link AuthHttpSettings#expectedOrigin()}. */
  public static SameOriginRequestValidator create(AuthHttpSettings settings) {
    return createForOrigin(settings.expectedOrigin());
  }

  /** Creates a validator bound to an already-normalized RFC 6454 origin string. */
  public static SameOriginRequestValidator createForOrigin(String expectedOrigin) {
    return new SameOriginRequestValidator(expectedOrigin);
  }

  /**
   * Evaluates single {@code Origin} and {@code Sec-Fetch-Site} header values and dispatches to
   * {@code onAllowed} or {@code onRejected} with a safe RFC 9457 detail string.
   */
  public <T> T route(
      @Nullable String originHeader,
      @Nullable String secFetchSiteHeader,
      Supplier<T> onAllowed,
      Function<String, T> onRejected) {
    var originHeaders = toHeaderList(originHeader);
    var secFetchSiteHeaders = toHeaderList(secFetchSiteHeader);
    return routeHeaders(originHeaders, secFetchSiteHeaders, onAllowed, onRejected);
  }

  /**
   * Evaluates all {@code Origin} and {@code Sec-Fetch-Site} header lines (rejecting duplicate
   * header lines) and dispatches to {@code onAllowed} or {@code onRejected} with a safe RFC 9457
   * detail string.
   */
  public <T> T routeHeaders(
      List<String> originHeaders,
      List<String> secFetchSiteHeaders,
      Supplier<T> onAllowed,
      Function<String, T> onRejected) {
    var rejection = evaluate(originHeaders, secFetchSiteHeaders);
    return dispatch(rejection, onAllowed, onRejected);
  }

  private Optional<Rejection> evaluate(
      List<String> originHeaders, List<String> secFetchSiteHeaders) {
    if (secFetchSiteHeaders.size() > 1) {
      return Optional.of(Rejection.DUPLICATE_FETCH_SITE);
    }
    if (originHeaders.size() > 1) {
      return Optional.of(Rejection.DUPLICATE_ORIGIN);
    }
    var secFetchSiteHeader = secFetchSiteHeaders.isEmpty() ? null : secFetchSiteHeaders.getFirst();
    if (isDisallowedFetchSite(secFetchSiteHeader)) {
      return Optional.of(Rejection.DISALLOWED_FETCH_SITE);
    }
    // TODO(dclements): Require the Origin header on mutating requests before 1.0.
    var originHeader = originHeaders.isEmpty() ? null : originHeaders.getFirst();
    if (originHeader != null && !matchesExpectedOrigin(originHeader)) {
      return Optional.of(Rejection.ORIGIN_MISMATCH);
    }
    return Optional.empty();
  }

  private <T> T dispatch(
      Optional<Rejection> rejection, Supplier<T> onAllowed, Function<String, T> onRejected) {
    if (rejection.isPresent()) {
      var rejected = rejection.orElseThrow();
      logger.warn("event=api.mutation.rejected reason={}", rejected.logReason);
      return onRejected.apply(rejected.detail);
    }
    return onAllowed.get();
  }

  boolean matchesExpectedOrigin(String rawOrigin) {
    return normalizeStrictOrigin(rawOrigin).map(expectedOrigin::equals).orElse(false);
  }

  private static ImmutableList<String> toHeaderList(@Nullable String headerValue) {
    return headerValue == null ? ImmutableList.of() : ImmutableList.of(headerValue);
  }

  static boolean isDisallowedFetchSite(@Nullable String secFetchSiteHeader) {
    return secFetchSiteHeader != null
        && !ALLOWED_SEC_FETCH_SITE.equals(secFetchSiteHeader.trim().toLowerCase(Locale.ROOT));
  }

  static Optional<String> normalizeStrictOrigin(String rawOrigin) {
    var trimmed = rawOrigin.trim();
    if (trimmed.isEmpty()) {
      return Optional.empty();
    }
    final URI parsed;
    try {
      parsed = URI.create(trimmed);
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
    return extractStrictOrigin(parsed);
  }

  private static Optional<String> extractStrictOrigin(URI uri) {
    var scheme = uri.getScheme();
    var host = uri.getHost();
    if (scheme == null
        || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
        || host == null
        || host.isBlank()) {
      return Optional.empty();
    }
    if (hasNonOriginComponents(uri)) {
      return Optional.empty();
    }
    return Optional.of(AuthHttpSettings.formatOrigin(scheme, host, uri.getPort()));
  }

  private static boolean hasNonOriginComponents(URI uri) {
    var rawPath = uri.getRawPath();
    return uri.getUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || (rawPath != null && !rawPath.isEmpty());
  }

  private enum Rejection {
    DUPLICATE_FETCH_SITE("duplicate_fetch_site", DUPLICATE_HEADER_DETAIL),
    DUPLICATE_ORIGIN("duplicate_origin", DUPLICATE_HEADER_DETAIL),
    DISALLOWED_FETCH_SITE("disallowed_fetch_site", DISALLOWED_FETCH_SITE_DETAIL),
    ORIGIN_MISMATCH("origin_mismatch", ORIGIN_MISMATCH_DETAIL);

    private final String logReason;
    private final String detail;

    Rejection(String logReason, String detail) {
      this.logReason = logReason;
      this.detail = detail;
    }
  }
}
