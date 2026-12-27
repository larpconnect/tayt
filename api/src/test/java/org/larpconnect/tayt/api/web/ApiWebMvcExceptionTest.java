package org.larpconnect.tayt.api.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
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
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ApiWebMvcExceptionTest(RestTestClient restTestClient) {
    this.restTestClient = restTestClient;
  }

  @Test
  void initiateGoogleLogin_invocationRejected_returnsOpenApiValid503WithRetryAfterAndHeaders() {
    var result =
        restTestClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(503);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(body)
        .contains("\"instance\":\"/api/auth/login/google\"")
        .contains("\"detail\":\"Service is temporarily busy; please retry\"");
    var mediaType = result.getResponseHeaders().getContentType();
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/login/google",
        503,
        mediaType == null ? null : mediaType.toString(),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void inspectSession_unexpectedException_returnsOpenApiValid500WithoutLeakingDetails() {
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
  void logout_getMethodNotSupported_returns405InsteadOf500() {
    var result =
        restTestClient.get().uri("/api/auth/logout").exchange().expectBody().returnResult();

    assertThat(result.getStatus().value()).isEqualTo(405);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.ALLOW)).contains("POST");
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
  void callback_errorResponseException_preserves400ProblemWithNoStoreAndAllowlistedInstance() {
    var result =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?code=c&state=s")
            .exchange()
            .expectBody()
            .returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);
    var mediaType = result.getResponseHeaders().getContentType();

    assertThat(result.getStatus().value()).isEqualTo(400);
    assertThat(body).contains("\"instance\":\"/api/auth/callback/google\"");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        400,
        mediaType == null ? null : mediaType.toString(),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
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
      return new ThrowingAuthService();
    }

    @Bean
    ProfileService profileService() {
      return TestProfileStubs.unauthorizedProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.unauthorizedPronounPresetService();
    }
  }

  private static final class ThrowingAuthService implements AuthService {
    @Override
    public SessionLookupResult inspectSession(@Nullable String rawSessionToken) {
      throw new IllegalStateException("secret-db-details");
    }

    @Override
    public LoginStartResult initiateGoogleLogin() {
      throw new InvocationRejectedException("limit reached", this);
    }

    @Override
    public CallbackResult completeGoogleCallback(
        @Nullable String code,
        @Nullable String state,
        @Nullable String rawBindingToken,
        @Nullable String error,
        @Nullable String errorDescription) {
      throw new ErrorResponseException(HttpStatus.BAD_REQUEST);
    }

    @Override
    public void logout(@Nullable String rawSessionToken) {}
  }
}
