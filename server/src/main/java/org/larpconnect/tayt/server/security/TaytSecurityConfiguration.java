package org.larpconnect.tayt.server.security;

import jakarta.servlet.DispatcherType;
import java.net.URI;
import java.time.Clock;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SameOriginRequestValidator;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcIdTokenVerifier;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * Explicit Spring Security 7 {@link SecurityFilterChain} configuration for {@code :server}.
 *
 * <p>Disables container {@code HttpSession}, {@code RequestCache}, form login, HTTP Basic, and
 * duplicate framework header writers; wires {@link DatabaseSecurityContextRepository}, {@link
 * DatabaseAuthorizationRequestRepository}, {@code http.csrf(csrf -> csrf.spa())}, {@link
 * SameOriginAndProbeFilter}, {@link Oauth2CeremonyGuardFilter}, {@code oauth2Login}, {@code
 * logout}, anonymous {@code /actuator/health/**} probes, and RFC 9457 {@code 401}/{@code 403}
 * handlers.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public final class TaytSecurityConfiguration {
  private static final String HEALTHZ_PATH = "/healthz";
  private static final String SAME_SITE_LAX = "Lax";
  private static final String CSRF_COOKIE_PATH = "/";

  /** Registers the lazy {@link GoogleLoginInitiator} with bounded provider cache and bulkhead. */
  @Bean
  public GoogleLoginInitiator googleLoginInitiator(
      GoogleOidcSettings googleOidcSettings,
      AdminAuthBulkhead adminAuthBulkhead,
      OidcDiscoveryClient oidcDiscoveryClient) {
    return GoogleLoginInitiator.create(googleOidcSettings, adminAuthBulkhead, oidcDiscoveryClient);
  }

  /**
   * Registers the {@link JwtDecoderFactory} delegating OIDC ID-token verification to {@link
   * OidcIdTokenVerifier}'s bounded {@code Caffeine}-cached {@code RS256} {@code NimbusJwtDecoder}.
   */
  @Bean
  public JwtDecoderFactory<ClientRegistration> oidcIdTokenJwtDecoderFactory(
      OidcIdTokenVerifier oidcIdTokenVerifier) {
    return registration ->
        oidcIdTokenVerifier.decoderFor(
            URI.create(registration.getProviderDetails().getJwkSetUri()));
  }

  /** Builds the single explicit {@link SecurityFilterChain} governing all HTTP endpoints. */
  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      AuthHttpSettings authHttpSettings,
      GoogleOidcSettings googleOidcSettings,
      GoogleLoginInitiator googleLoginInitiator,
      GoogleOidcClient googleOidcClient,
      AdminAuthBulkhead adminAuthBulkhead,
      AdminBootstrapSettings adminBootstrapSettings,
      OpaqueTokenGenerator opaqueTokenGenerator,
      Clock clock)
      throws Exception {
    var cookieSupport = SessionCookieSupport.create(authHttpSettings);
    var securityContextRepository =
        DatabaseSecurityContextRepository.create(adminAuthBulkhead, cookieSupport, clock);
    configureCoreChain(http, authHttpSettings, cookieSupport, securityContextRepository);
    configureOauth2Login(
        http,
        authHttpSettings,
        googleOidcSettings,
        googleLoginInitiator,
        googleOidcClient,
        adminAuthBulkhead,
        adminBootstrapSettings,
        cookieSupport,
        securityContextRepository,
        opaqueTokenGenerator,
        clock);
    configureLogout(http, adminAuthBulkhead, cookieSupport);
    configureAuthorization(http);
    return http.build();
  }

  private static void configureCoreChain(
      HttpSecurity http,
      AuthHttpSettings authHttpSettings,
      SessionCookieSupport cookieSupport,
      DatabaseSecurityContextRepository securityContextRepository)
      throws Exception {
    var csrfTokenRepository = createCsrfTokenRepository(authHttpSettings);
    var sameOriginFilter =
        SameOriginAndProbeFilter.create(
            SameOriginRequestValidator.create(authHttpSettings), cookieSupport);
    http.sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(cache -> cache.requestCache(createNullRequestCache()))
        .securityContext(context -> context.securityContextRepository(securityContextRepository))
        .headers(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokenRepository))
        .addFilterBefore(sameOriginFilter, CsrfFilter.class)
        .exceptionHandling(exceptions ->
            exceptions
                .authenticationEntryPoint(TaytAuthenticationEntryPoint.create(cookieSupport))
                .accessDeniedHandler(TaytAccessDeniedHandler.create()));
  }

  private static void configureOauth2Login(
      HttpSecurity http,
      AuthHttpSettings authHttpSettings,
      GoogleOidcSettings googleOidcSettings,
      GoogleLoginInitiator googleLoginInitiator,
      GoogleOidcClient googleOidcClient,
      AdminAuthBulkhead adminAuthBulkhead,
      AdminBootstrapSettings adminBootstrapSettings,
      SessionCookieSupport cookieSupport,
      DatabaseSecurityContextRepository securityContextRepository,
      OpaqueTokenGenerator opaqueTokenGenerator,
      Clock clock)
      throws Exception {
    var authorizationRequestRepository =
        DatabaseAuthorizationRequestRepository.create(
            adminAuthBulkhead,
            googleOidcSettings,
            authHttpSettings,
            cookieSupport,
            opaqueTokenGenerator,
            clock);
    var clientRegistrationRepository =
        LazyGoogleClientRegistrationRepository.create(
            googleOidcSettings, authHttpSettings, googleLoginInitiator);
    var ceremonyGuardFilter =
        Oauth2CeremonyGuardFilter.create(
            googleOidcSettings, googleLoginInitiator, adminAuthBulkhead, cookieSupport, clock);
    var requestResolver =
        TaytOauth2AuthorizationRequestResolver.create(
            googleOidcSettings, authHttpSettings, opaqueTokenGenerator);
    var tokenClient = TaytOauth2AccessTokenResponseClient.create(googleOidcClient);
    var oidcUserService =
        TaytOidcUserService.create(
            adminAuthBulkhead,
            authHttpSettings,
            adminBootstrapSettings,
            opaqueTokenGenerator,
            clock);
    http.addFilterBefore(ceremonyGuardFilter, OAuth2AuthorizationRequestRedirectFilter.class)
        .oauth2Login(oauth2 ->
            oauth2
                .clientRegistrationRepository(clientRegistrationRepository)
                .authorizedClientRepository(NoOpOauth2AuthorizedClientRepository.create())
                .securityContextRepository(securityContextRepository)
                .authorizationEndpoint(authorization ->
                    authorization
                        .baseUri(AuthCeremonyRoutes.LOGIN_BASE_URI)
                        .authorizationRequestResolver(requestResolver)
                        .authorizationRequestRepository(authorizationRequestRepository))
                .redirectionEndpoint(
                    redirection -> redirection.baseUri(AuthCeremonyRoutes.CALLBACK_BASE_URI + "/*"))
                .tokenEndpoint(token -> token.accessTokenResponseClient(tokenClient))
                .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUserService))
                .successHandler(
                    TaytOauth2AuthenticationSuccessHandler.create(
                        adminAuthBulkhead, authHttpSettings, cookieSupport))
                .failureHandler(TaytOauth2AuthenticationFailureHandler.create(cookieSupport)));
  }

  private static void configureLogout(
      HttpSecurity http, AdminAuthBulkhead adminAuthBulkhead, SessionCookieSupport cookieSupport)
      throws Exception {
    http.logout(logout ->
        logout
            .logoutRequestMatcher(
                PathPatternRequestMatcher.pathPattern(
                    HttpMethod.POST, AuthCeremonyRoutes.LOGOUT_PATH))
            .invalidateHttpSession(false)
            .clearAuthentication(true)
            .addLogoutHandler(DatabaseSessionLogoutHandler.create(adminAuthBulkhead, cookieSupport))
            .logoutSuccessHandler(TaytLogoutSuccessHandler.create()));
  }

  private static void configureAuthorization(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(authorize ->
        authorize
            .dispatcherTypeMatchers(DispatcherType.ERROR)
            .permitAll()
            .requestMatchers(EndpointRequest.to(HealthEndpoint.class))
            .permitAll()
            .requestMatchers(HEALTHZ_PATH)
            .permitAll()
            .requestMatchers(HttpMethod.GET, AuthController.SESSION_PATH)
            .permitAll()
            .requestMatchers(HttpMethod.GET, AuthCeremonyRoutes.GOOGLE_LOGIN_PATH)
            .permitAll()
            .requestMatchers(HttpMethod.GET, AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH)
            .permitAll()
            .requestMatchers(HttpMethod.POST, AuthCeremonyRoutes.LOGOUT_PATH)
            .permitAll()
            .requestMatchers("/api/v1/**")
            .authenticated()
            .anyRequest()
            .denyAll());
  }

  static CookieCsrfTokenRepository createCsrfTokenRepository(AuthHttpSettings authHttpSettings) {
    var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
    repository.setCookiePath(CSRF_COOKIE_PATH);
    repository.setCookieCustomizer(
        cookie -> cookie.sameSite(SAME_SITE_LAX).secure(authHttpSettings.secureCookie()));
    return repository;
  }

  private static NullRequestCache createNullRequestCache() {
    return new NullRequestCache();
  }
}
