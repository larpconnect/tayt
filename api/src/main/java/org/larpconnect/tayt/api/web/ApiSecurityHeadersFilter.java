package org.larpconnect.tayt.api.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Servlet filter applying defense-in-depth HTTP security headers to all Spring MVC API responses.
 */
public final class ApiSecurityHeadersFilter extends OncePerRequestFilter implements Ordered {
  /** Filter order executing before {@link ApiTraceIdFilter} and {@link ApiMutationGuardFilter}. */
  public static final int FILTER_ORDER = -20_000;

  static final String X_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options";
  static final String NOSNIFF = "nosniff";
  static final String REFERRER_POLICY = "Referrer-Policy";
  static final String NO_REFERRER = "no-referrer";
  static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";
  static final String API_CSP = "default-src 'none'; frame-ancestors 'none'";
  static final String PERMISSIONS_POLICY = "Permissions-Policy";
  static final String API_PERMISSIONS_POLICY =
      "accelerometer=(), camera=(), geolocation=(), gyroscope=(), magnetometer=(), "
          + "microphone=(), payment=(), usb=()";

  private ApiSecurityHeadersFilter() {}

  /** Creates a new {@link ApiSecurityHeadersFilter}. */
  public static ApiSecurityHeadersFilter create() {
    return new ApiSecurityHeadersFilter();
  }

  @Override
  public int getOrder() {
    return FILTER_ORDER;
  }

  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    response.setHeader(X_CONTENT_TYPE_OPTIONS, NOSNIFF);
    response.setHeader(REFERRER_POLICY, NO_REFERRER);
    response.setHeader(CONTENT_SECURITY_POLICY, API_CSP);
    response.setHeader(PERMISSIONS_POLICY, API_PERMISSIONS_POLICY);
    filterChain.doFilter(request, response);
  }
}
