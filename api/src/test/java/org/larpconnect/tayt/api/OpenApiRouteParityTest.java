package org.larpconnect.tayt.api;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Sets;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.larpconnect.tayt.test.openapi.OpenApiRoute;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@WebMvcTest
@ContextConfiguration(classes = OpenApiRouteParityTest.SliceConfiguration.class)
final class OpenApiRouteParityTest {
  private final RequestMappingHandlerMapping handlerMapping;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  OpenApiRouteParityTest(RequestMappingHandlerMapping handlerMapping) {
    this.handlerMapping = handlerMapping;
  }

  @Test
  void assertRouteParity_springRoutesMatchOpenApi_succeedsOneToOne() {
    var openApiRoutes = contractValidator.declaredRoutes();
    var springRoutes = extractSpringRoutes(handlerMapping);

    assertThat(openApiRoutes)
        .containsExactlyInAnyOrder(
            new OpenApiRoute("GET", "/healthz"),
            new OpenApiRoute("GET", "/api/auth/session"),
            new OpenApiRoute("GET", "/api/auth/login/google"),
            new OpenApiRoute("GET", "/api/auth/callback/google"),
            new OpenApiRoute("POST", "/api/auth/logout"),
            new OpenApiRoute("GET", "/api/v1/users/{user}/profile"),
            new OpenApiRoute("PATCH", "/api/v1/users/{user}/profile"),
            new OpenApiRoute("POST", "/api/v1/users/{user}:completeOnboarding"),
            new OpenApiRoute("GET", "/api/v1/pronounPresets"),
            new OpenApiRoute("GET", "/api/v1/pronounPresets/{pronounPreset}"));
    assertRouteParity(openApiRoutes, springRoutes);
  }

  @Test
  void assertRouteParity_undocumentedSpringRoute_throwsAssertionError() {
    var openApiRoutes = contractValidator.declaredRoutes();
    try (var context = new AnnotationConfigApplicationContext()) {
      context.register(SliceConfiguration.class, UndocumentedController.class);
      context.refresh();
      var extraMapping = new RequestMappingHandlerMapping();
      extraMapping.setApplicationContext(context);
      extraMapping.afterPropertiesSet();
      var springRoutes = extractSpringRoutes(extraMapping);

      assertThatThrownBy(() -> assertRouteParity(openApiRoutes, springRoutes))
          .isInstanceOf(AssertionError.class)
          .hasMessageContaining("GET /undocumented");
    }
  }

  @Test
  void assertRouteParity_unimplementedOpenApiRoute_throwsAssertionError() {
    var specWithMissingRoute =
        """
        {
          "openapi": "3.1.0",
          "info": { "title": "Drift Test", "version": "0.1.0" },
          "paths": {
            "/healthz": { "get": { "responses": {} } },
            "/missing": { "post": { "responses": {} } }
          }
        }
        """;
    var openApiRoutes = OpenApiContractValidator.fromJson(specWithMissingRoute).declaredRoutes();
    var springRoutes = extractSpringRoutes(handlerMapping);

    assertThatThrownBy(() -> assertRouteParity(openApiRoutes, springRoutes))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("POST /missing");
  }

  private ImmutableSet<OpenApiRoute> extractSpringRoutes(RequestMappingHandlerMapping mapping) {
    var routes = ImmutableSet.<OpenApiRoute>builder();
    for (var entry : mapping.getHandlerMethods().entrySet()) {
      if (ErrorController.class.isAssignableFrom(entry.getValue().getBeanType())) {
        continue;
      }
      var patterns = entry.getKey().getPatternValues();
      var methods = entry.getKey().getMethodsCondition().getMethods();
      for (var pattern : patterns) {
        if (methods.isEmpty()) {
          routes.add(new OpenApiRoute("ANY", pattern));
        } else {
          for (var requestMethod : methods) {
            routes.add(new OpenApiRoute(requestMethod.name(), pattern));
          }
        }
      }
    }
    return routes.build();
  }

  private void assertRouteParity(
      ImmutableSet<OpenApiRoute> openApiRoutes, ImmutableSet<OpenApiRoute> springRoutes) {
    var missingFromSpring =
        Sets.difference(openApiRoutes, springRoutes).stream()
            .map(OpenApiRoute::format)
            .sorted()
            .collect(toImmutableList());
    var undocumentedInOpenApi =
        Sets.difference(springRoutes, openApiRoutes).stream()
            .map(OpenApiRoute::format)
            .sorted()
            .collect(toImmutableList());
    assertThat(missingFromSpring)
        .withFailMessage("OpenAPI routes missing from Spring MVC: %s", missingFromSpring)
        .isEmpty();
    assertThat(undocumentedInOpenApi)
        .withFailMessage("Spring MVC routes undocumented in OpenAPI: %s", undocumentedInOpenApi)
        .isEmpty();
  }

  @Configuration(proxyBeanMethods = false)
  @Import(ApiModuleConfiguration.class)
  static final class SliceConfiguration {
    @Bean
    DefaultHealthContributorRegistry healthContributorRegistry() {
      return new DefaultHealthContributorRegistry();
    }

    @Bean
    ApplicationAvailabilityBean applicationAvailability() {
      return new ApplicationAvailabilityBean();
    }

    @Bean
    AuthService authService() {
      return new StubAuthService();
    }

    @Bean
    ProfileService profileService() {
      return new StubProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return new StubPronounPresetService();
    }
  }

  @RestController
  static final class UndocumentedController {
    @GetMapping("/undocumented")
    String undocumented() {
      return "undocumented";
    }
  }
}
