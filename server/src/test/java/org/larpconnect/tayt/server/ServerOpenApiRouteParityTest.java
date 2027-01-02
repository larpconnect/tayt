package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Sets;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Combined OpenAPI route-parity guard for {@code :server}, verifying that all non-error Spring MVC
 * routes plus Spring Security {@link SecurityFilterChain} authentication ceremony routes match
 * {@code 100%} of {@code openapi.json} with zero overlap and fail closed on disallowed methods or
 * paths.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"management.server.port=0"})
final class ServerOpenApiRouteParityTest {
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  private final RequestMappingHandlerMapping handlerMapping;
  private final SecurityFilterChain securityFilterChain;
  private final RestTestClient publicClient;

  @Autowired
  ServerOpenApiRouteParityTest(
      @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
      SecurityFilterChain securityFilterChain,
      @LocalServerPort int serverPort) {
    this.handlerMapping = handlerMapping;
    this.securityFilterChain = securityFilterChain;
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @Test
  void combinedMvcAndSecurityCeremonyRoutes_againstOpenApiContract_matchOneToOneWithZeroOverlap() {
    var mvcRoutes = collectMvcRoutes();
    var ceremonyRoutes = collectDeclaredCeremonyRoutes();
    var overlap = Sets.intersection(mvcRoutes, ceremonyRoutes);
    assertThat(overlap)
        .as("MVC and SecurityFilterChain ceremony routes must not overlap")
        .isEmpty();

    var combined = Sets.union(mvcRoutes, ceremonyRoutes);
    var openApiRoutes =
        contractValidator.declaredRoutes().stream()
            .map(route -> route.method() + " " + route.path())
            .collect(ImmutableSet.toImmutableSet());
    assertThat(combined).hasSize(22).containsExactlyInAnyOrderElementsOf(openApiRoutes);

    assertSecurityFilterChainMatchesCeremonyRoutes();
    assertLiveCeremonyDispatchAndFailClosedPaths();
  }

  private ImmutableSet<String> collectMvcRoutes() {
    var routes = ImmutableSet.<String>builder();
    handlerMapping
        .getHandlerMethods()
        .forEach((mappingInfo, handlerMethod) -> {
          if (ErrorController.class.isAssignableFrom(handlerMethod.getBeanType())) {
            return;
          }
          var methods = mappingInfo.getMethodsCondition().getMethods();
          var patterns = requireNonNull(mappingInfo.getPathPatternsCondition()).getPatternValues();
          for (var method : methods) {
            for (var pattern : patterns) {
              routes.add(method.name() + " " + pattern);
            }
          }
        });
    return routes.build();
  }

  private static ImmutableSet<String> collectDeclaredCeremonyRoutes() {
    return AuthCeremonyRoutes.ALL.stream()
        .map(route -> route.method() + " " + route.path())
        .collect(ImmutableSet.toImmutableSet());
  }

  private void assertSecurityFilterChainMatchesCeremonyRoutes() {
    for (var route : AuthCeremonyRoutes.ALL) {
      var request = new MockHttpServletRequest(route.method(), route.path());
      assertThat(securityFilterChain.matches(request))
          .as("SecurityFilterChain must match %s %s", route.method(), route.path())
          .isTrue();
    }
    var filterTypes = securityFilterChain.getFilters().stream().map(Object::getClass).toList();
    assertThat(filterTypes)
        .contains(
            OAuth2AuthorizationRequestRedirectFilter.class,
            OAuth2LoginAuthenticationFilter.class,
            LogoutFilter.class);
  }

  private void assertLiveCeremonyDispatchAndFailClosedPaths() {
    publicClient.get().uri("/api/auth/login/google").exchange().expectStatus().isEqualTo(503);
    publicClient.get().uri("/api/auth/callback/google").exchange().expectStatus().isEqualTo(503);
    publicClient.post().uri("/api/auth/logout").exchange().expectStatus().isEqualTo(403);
    var sessionRes =
        publicClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var xsrfCookie =
        requireNonNull(sessionRes.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).stream()
            .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
            .findFirst()
            .orElseThrow();
    var xsrfPair = xsrfCookie.split(";", 2)[0];
    var xsrfToken = xsrfPair.substring("XSRF-TOKEN=".length());
    publicClient
        .post()
        .uri("/api/auth/logout")
        .header(HttpHeaders.COOKIE, xsrfPair)
        .header("X-XSRF-TOKEN", xsrfToken)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .exchange()
        .expectStatus()
        .isEqualTo(204);
    publicClient.get().uri("/api/auth/logout").exchange().expectStatus().isEqualTo(401);
    publicClient.post().uri("/api/auth/login/google").exchange().expectStatus().isEqualTo(403);
    publicClient.get().uri("/api/auth/login/unknown").exchange().expectStatus().isEqualTo(401);
    publicClient.get().uri("/api/v1/studioInvites").exchange().expectStatus().isEqualTo(401);
    publicClient.post().uri("/api/v1/studioInvites").exchange().expectStatus().isEqualTo(403);
    publicClient.get().uri("/api/v1/studioRequests").exchange().expectStatus().isEqualTo(401);
    publicClient.post().uri("/api/v1/studioRequests").exchange().expectStatus().isEqualTo(403);
  }
}
