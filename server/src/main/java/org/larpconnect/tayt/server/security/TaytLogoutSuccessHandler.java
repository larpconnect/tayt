package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;

/**
 * {@link LogoutSuccessHandler} completing {@code POST /api/auth/logout} with idempotent HTTP {@code
 * 204 No Content} and {@code Cache-Control: no-store}.
 */
final class TaytLogoutSuccessHandler implements LogoutSuccessHandler {
  private static final String NO_STORE_CACHE_CONTROL = "no-store";

  private TaytLogoutSuccessHandler() {}

  static TaytLogoutSuccessHandler create() {
    return new TaytLogoutSuccessHandler();
  }

  @Override
  public void onLogoutSuccess(
      HttpServletRequest request,
      HttpServletResponse response,
      @Nullable Authentication authentication) {
    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE_CACHE_CONTROL);
  }
}
