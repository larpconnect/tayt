package org.larpconnect.tayt.api;

import java.util.List;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Minimal test-only {@link SecurityFilterChain} configuration for {@code :api} {@code @WebMvcTest}
 * slices, permitting {@code /healthz} and {@code /api/auth/session} while enabling {@code
 * spring-security-test} {@code @AuthenticationPrincipal} injection on {@code /api/v1/**}.
 */
@Configuration(proxyBeanMethods = false)
public final class TestApiSecurityConfiguration {
  public static final UserId SAMPLE_USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000010");
  public static final PublicUserId SAMPLE_PUBLIC_USER_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  public static final TaytAuthenticatedPrincipal SAMPLE_PRINCIPAL =
      new TaytAuthenticatedPrincipal(SAMPLE_USER_ID, SAMPLE_PUBLIC_USER_ID);

  @Bean
  SecurityFilterChain testApiSecurityFilterChain(HttpSecurity http) throws Exception {
    return http.csrf(AbstractHttpConfigurer::disable)
        .headers(AbstractHttpConfigurer::disable)
        .authorizeHttpRequests(auth ->
            auth.requestMatchers("/healthz", AuthController.SESSION_PATH)
                .permitAll()
                .anyRequest()
                .authenticated())
        .build();
  }

  /** Creates an authenticated Spring Security token carrying {@link #SAMPLE_PRINCIPAL}. */
  public static Authentication sampleAuthentication() {
    return authenticationFor(SAMPLE_PRINCIPAL);
  }

  /** Creates an authenticated Spring Security token carrying {@code principal}. */
  public static Authentication authenticationFor(TaytAuthenticatedPrincipal principal) {
    return UsernamePasswordAuthenticationToken.authenticated(
        principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
  }
}
