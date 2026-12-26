package org.larpconnect.tayt.api.auth;

import com.google.common.collect.ImmutableSet;
import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pure origin-protection evaluator for {@code POST /api/auth/logout}.
 *
 * <p>When {@code Sec-Fetch-Site} is present, only {@code same-origin} and {@code none}
 * (case-insensitive) are allow-listed; {@code cross-site}, {@code same-site}, and any other value
 * are rejected with HTTP 403. When {@code Origin} is present, it must strictly match the configured
 * public origin.
 *
 * <p>Requests omitting both {@code Origin} and {@code Sec-Fetch-Site} are intentionally accepted so
 * non-browser CLI and API clients (which do not attach browser Fetch Metadata or {@code Origin}
 * headers) can invoke logout with their session cookie. Browsers always emit at least {@code
 * Origin} on cross-origin and same-origin {@code POST} requests.
 */
final class LogoutOriginValidator {
  private static final ImmutableSet<String> ALLOWED_SEC_FETCH_SITES =
      ImmutableSet.of("same-origin", "none");
  private static final String DISALLOWED_FETCH_SITE_DETAIL =
      "Cross-site or non-same-origin logout requests are forbidden.";
  private static final String ORIGIN_MISMATCH_DETAIL =
      "Logout request Origin header does not match the configured public origin.";

  private final Logger logger = LoggerFactory.getLogger(LogoutOriginValidator.class);
  private final String expectedOrigin;

  private LogoutOriginValidator(String expectedOrigin) {
    this.expectedOrigin = expectedOrigin;
  }

  static LogoutOriginValidator create(AuthHttpSettings settings) {
    return createForOrigin(settings.expectedOrigin());
  }

  static LogoutOriginValidator createForOrigin(String expectedOrigin) {
    return new LogoutOriginValidator(expectedOrigin);
  }

  <T> T route(
      @Nullable String originHeader,
      @Nullable String secFetchSiteHeader,
      Supplier<T> onAllowed,
      Function<String, T> onRejected) {
    if (isDisallowedFetchSite(secFetchSiteHeader)) {
      logger.warn("event=auth.logout.rejected reason=disallowed_fetch_site");
      return onRejected.apply(DISALLOWED_FETCH_SITE_DETAIL);
    }
    if (originHeader != null && !matchesExpectedOrigin(originHeader)) {
      logger.warn("event=auth.logout.rejected reason=origin_mismatch");
      return onRejected.apply(ORIGIN_MISMATCH_DETAIL);
    }
    return onAllowed.get();
  }

  boolean matchesExpectedOrigin(String rawOrigin) {
    return normalizeStrictOrigin(rawOrigin).map(expectedOrigin::equals).orElse(false);
  }

  static boolean isDisallowedFetchSite(@Nullable String secFetchSiteHeader) {
    return secFetchSiteHeader != null
        && !ALLOWED_SEC_FETCH_SITES.contains(secFetchSiteHeader.trim().toLowerCase(Locale.ROOT));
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
}
