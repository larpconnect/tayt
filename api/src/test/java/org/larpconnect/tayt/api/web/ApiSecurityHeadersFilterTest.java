package org.larpconnect.tayt.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

final class ApiSecurityHeadersFilterTest {
  @Test
  void doFilterInternal_anyRequest_addsDefenseInDepthSecurityHeaders()
      throws ServletException, IOException {
    var filter = ApiSecurityHeadersFilter.create();
    var request = new MockHttpServletRequest("GET", "/api/auth/session");
    var response = new MockHttpServletResponse();
    var chain = new MockFilterChain();

    filter.doFilter(request, response, chain);

    assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(response.getHeader("Content-Security-Policy"))
        .isEqualTo("default-src 'none'; frame-ancestors 'none'");
    assertThat(response.getHeader("Permissions-Policy"))
        .isEqualTo(
            "accelerometer=(), camera=(), geolocation=(), gyroscope=(), magnetometer=(), "
                + "microphone=(), payment=(), usb=()");
  }

  @Test
  void shouldNotFilterErrorDispatch_byDefault_returnsFalse() {
    var filter = ApiSecurityHeadersFilter.create();

    assertThat(filter.shouldNotFilterErrorDispatch()).isFalse();
  }
}
