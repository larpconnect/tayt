package org.larpconnect.tayt.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.ErrorResponseException;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = ApiWebMvcExceptionTest.SliceConfiguration.class)
final class ApiWebMvcExceptionTest {
  private final RestTestClient restTestClient;
  private final ThrowingAuthSessionService authSessionService;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  ApiWebMvcExceptionTest(
      RestTestClient restTestClient, ThrowingAuthSessionService authSessionService) {
    this.restTestClient = restTestClient;
    this.authSessionService = authSessionService;
  }

  @Test
  void inspectSession_invocationRejected_returnsOpenApiValid503WithRetryAfterAndHeaders() {
    authSessionService.toThrow =
        new InvocationRejectedException("limit reached", authSessionService);

    var result =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(503);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(body)
        .contains("\"instance\":\"/api/auth/session\"")
        .contains("\"detail\":\"Service is temporarily busy; please retry\"");
    var mediaType = result.getResponseHeaders().getContentType();
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/session",
        503,
        mediaType == null ? null : mediaType.toString(),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void inspectSession_unexpectedException_returnsOpenApiValid500WithoutLeakingDetails() {
    authSessionService.toThrow = new IllegalStateException("secret-db-details");

    var result =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);
    var mediaType = result.getResponseHeaders().getContentType();

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body)
        .contains("\"instance\":\"/api/auth/session\"")
        .doesNotContain("secret-db-details");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/session",
        500,
        mediaType == null ? null : mediaType.toString(),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void inspectSession_postMethodNotSupported_returns405InsteadOf500() {
    var result =
        restTestClient.post().uri("/api/auth/session").exchange().expectBody().returnResult();

    assertThat(result.getStatus().value()).isEqualTo(405);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.ALLOW)).contains("GET");
    assertThat(result.getResponseHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
  }

  @Test
  void inspectSession_unsupportedAcceptHeader_returns406InsteadOf500() {
    var result =
        restTestClient
            .get()
            .uri("/api/auth/session")
            .accept(MediaType.APPLICATION_XML)
            .exchange()
            .expectBody()
            .returnResult();

    assertThat(result.getStatus().value()).isEqualTo(406);
    assertThat(result.getResponseHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
  }

  @Test
  void inspectSession_errorResponseException_preservesStatusWithNoStoreAndAllowlistedInstance() {
    authSessionService.toThrow = new ErrorResponseException(HttpStatus.BAD_REQUEST);

    var result =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(result.getResponseHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(body).contains("\"instance\":\"/api/auth/session\"");
  }

  @Configuration(proxyBeanMethods = false)
  @Import({ApiModuleConfiguration.class, TestApiSecurityConfiguration.class})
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
    ThrowingAuthSessionService authSessionService() {
      return new ThrowingAuthSessionService();
    }

    @Bean
    ProfileService profileService() {
      return TestProfileStubs.unauthorizedProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.emptyPronounPresetService();
    }

    @Bean
    StudioService studioService() {
      return TestProfileStubs.emptyStudioService();
    }

    @Bean
    StudioInviteService studioInviteService() {
      return TestProfileStubs.emptyStudioInviteService();
    }

    @Bean
    StudioRequestService studioRequestService() {
      return TestProfileStubs.emptyStudioRequestService();
    }
  }

  static final class ThrowingAuthSessionService implements AuthSessionService {
    private RuntimeException toThrow = new IllegalStateException("secret-db-details");

    @Override
    public SessionLookupResult inspectSession(
        @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {
      throw toThrow;
    }
  }
}
