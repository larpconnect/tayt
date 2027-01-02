package org.larpconnect.tayt.api.web;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.AuthController;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;

final class ApiExceptionHandlerTest {
  private final ApiExceptionHandler handler = ApiExceptionHandler.create();

  @Test
  void handleInvocationRejected_knownAuthAndV1Paths_returns503WithGeneralizedDetailAndRetryAfter() {
    var authRequest = new MockHttpServletRequest("GET", AuthCeremonyRoutes.GOOGLE_LOGIN_PATH);
    var v1Request = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");

    var authResponse = handler.handleInvocationRejected(authRequest);
    var v1Response = handler.handleInvocationRejected(v1Request);
    var authBody = requireNonNull(authResponse.getBody());
    var v1Body = requireNonNull(v1Response.getBody());

    assertThat(authResponse.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(authResponse.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(authResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(authResponse.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(authBody.status()).isEqualTo(503);
    assertThat(authBody.detail()).isEqualTo("Service is temporarily busy; please retry");
    assertThat(authBody.instance()).isEqualTo(URI.create(AuthCeremonyRoutes.GOOGLE_LOGIN_PATH));
    assertThat(v1Body.detail()).isEqualTo("Service is temporarily busy; please retry");
    assertThat(v1Body.instance()).isEqualTo(URI.create("/api/v1/users/me/profile"));
  }

  @Test
  void handlePayloadTooLarge_v1MutationPath_returns413ProblemWithNoStore() {
    var request = new MockHttpServletRequest("PATCH", "/api/v1/users/me/profile");

    var response = handler.handlePayloadTooLarge(request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(body.status()).isEqualTo(413);
    assertThat(body.title()).isEqualTo("Content Too Large");
    assertThat(body.instance()).isEqualTo(URI.create("/api/v1/users/me/profile"));
  }

  @Test
  void handleBadRequest_httpMessageNotReadableWrappingPayloadTooLarge_returns413Problem() {
    var request = new MockHttpServletRequest("POST", "/api/v1/users/me:completeOnboarding");
    HttpInputMessage emptyMessage = new MockHttpInputMessage(new ByteArrayInputStream(new byte[0]));
    var cause = new IllegalStateException("wrapped", PayloadTooLargeException.exceeding(32_768L));
    var exception = new HttpMessageNotReadableException("JSON parse error", cause, emptyMessage);

    var response = handler.handleBadRequest(exception, request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(body.status()).isEqualTo(413);
    assertThat(body.instance()).isEqualTo(URI.create("/api/v1/users/me:completeOnboarding"));
  }

  @Test
  void handleErrorResponse_methodNotAllowed_preserves405AndAllowHeader() {
    var request = new MockHttpServletRequest("GET", AuthCeremonyRoutes.LOGOUT_PATH);
    var exception = new HttpRequestMethodNotSupportedException("GET", List.of("POST"));

    var response = handler.handleErrorResponse(exception, request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getHeaders().getFirst(HttpHeaders.ALLOW)).isEqualTo("POST");
    assertThat(body.status()).isEqualTo(405);
    assertThat(body.title()).isEqualTo("Method Not Allowed");
    assertThat(body.instance()).isEqualTo(URI.create(AuthCeremonyRoutes.LOGOUT_PATH));
  }

  @Test
  void handleErrorResponse_notAcceptableAndBindingFailure_preserve4xxStatuses() {
    var sessionRequest = new MockHttpServletRequest("GET", AuthController.SESSION_PATH);
    var callbackRequest =
        new MockHttpServletRequest("GET", AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH);

    var notAcceptable =
        handler.handleErrorResponse(
            new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
            sessionRequest);
    var bindingFailure =
        handler.handleErrorResponse(
            new ServletRequestBindingException("secret-header-detail"), callbackRequest);

    assertThat(notAcceptable.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
    assertThat(requireNonNull(notAcceptable.getBody()).status()).isEqualTo(406);
    assertThat(bindingFailure.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(requireNonNull(bindingFailure.getBody()).detail())
        .doesNotContain("secret-header-detail");
  }

  @Test
  void handleErrorResponse_unregisteredStatusCode_usesGenericClientErrorTitle() {
    var request = new MockHttpServletRequest("GET", AuthController.SESSION_PATH);
    var exception = new ErrorResponseException(HttpStatusCode.valueOf(499));

    var response = handler.handleErrorResponse(exception, request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode().value()).isEqualTo(499);
    assertThat(body.title()).isEqualTo("Request Error");
    assertThat(body.instance()).isEqualTo(URI.create(AuthController.SESSION_PATH));
  }

  @Test
  void handleBadRequest_typeMismatch_returns400WithNoStoreAndExplicitInstance() {
    var request = new MockHttpServletRequest("GET", AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH);
    var exception = new TypeMismatchException("bad-value", Integer.class);

    var response = handler.handleBadRequest(exception, request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(body.status()).isEqualTo(400);
    assertThat(body.instance()).isEqualTo(URI.create(AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH));
  }

  @Test
  void handleUnexpectedException_knownUnknownAndNullPaths_returnsGeneric500WithoutLeakingDetails() {
    var knownRequest = new MockHttpServletRequest("GET", AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH);
    var unknownRequest = new MockHttpServletRequest("GET", "/api/auth/untrusted/../path");
    var nullUriRequest = new MockHttpServletRequest();
    nullUriRequest.setRequestURI(null);
    var failure = new IllegalStateException("secret-sql-error-password=xyz");

    var knownResponse = handler.handleUnexpectedException(failure, knownRequest);
    var unknownResponse = handler.handleUnexpectedException(failure, unknownRequest);
    var nullUriResponse = handler.handleUnexpectedException(failure, nullUriRequest);
    var knownBody = requireNonNull(knownResponse.getBody());
    var unknownBody = requireNonNull(unknownResponse.getBody());
    var nullUriBody = requireNonNull(nullUriResponse.getBody());

    assertThat(knownResponse.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(knownResponse.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(knownBody.instance()).isEqualTo(URI.create(AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH));
    assertThat(knownBody.detail()).doesNotContain("secret-sql-error").doesNotContain("password");
    assertThat(unknownBody.instance()).isEqualTo(URI.create("/api/auth"));
    assertThat(nullUriBody.instance()).isEqualTo(URI.create("/api/auth"));
  }

  @Test
  void handleUnexpectedException_v1Paths_preservesSafeV1InstancesAndFallsBackOnUntrustedV1Paths() {
    var profileMe = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");
    var profileUuid =
        new MockHttpServletRequest(
            "PATCH", "/api/v1/users/f47ac10b-58cc-4372-a567-0e02b2c3d479/profile");
    var onboardingMe = new MockHttpServletRequest("POST", "/api/v1/users/me:completeOnboarding");
    var onboardingUuid =
        new MockHttpServletRequest(
            "POST", "/api/v1/users/f47ac10b-58cc-4372-a567-0e02b2c3d479:completeOnboarding");
    var presets = new MockHttpServletRequest("GET", "/api/v1/pronounPresets");
    var preset =
        new MockHttpServletRequest(
            "GET", "/api/v1/pronounPresets/01a2afa5-ac00-7000-8000-000000000001");
    var untrustedV1 = new MockHttpServletRequest("GET", "/api/v1/users/../evil/profile");
    var failure = new IllegalStateException("secret-v1-db-error");

    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, profileMe).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/users/me/profile"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, profileUuid).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/users/f47ac10b-58cc-4372-a567-0e02b2c3d479/profile"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, onboardingMe).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/users/me:completeOnboarding"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, onboardingUuid).getBody())
                .instance())
        .isEqualTo(
            URI.create("/api/v1/users/f47ac10b-58cc-4372-a567-0e02b2c3d479:completeOnboarding"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, presets).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/pronounPresets"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, preset).getBody()).instance())
        .isEqualTo(URI.create("/api/v1/pronounPresets/01a2afa5-ac00-7000-8000-000000000001"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, untrustedV1).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1"));
  }

  @Test
  void handleUnexpectedException_studioV1Paths_preservesSafeInstancesAndFallsBackOnInvalidPath() {
    var studios = new MockHttpServletRequest("POST", "/api/v1/studios");
    var studioUuid =
        new MockHttpServletRequest("GET", "/api/v1/studios/f47ac10b-58cc-4372-a567-0e02b2c3d479");
    var studioAlias = new MockHttpServletRequest("GET", "/api/v1/studios/emerald-troupe");
    var studioInvalid = new MockHttpServletRequest("GET", "/api/v1/studios/1st-invalid");
    var failure = new IllegalStateException("secret-v1-db-error");

    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, studios).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/studios"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, studioUuid).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/studios/f47ac10b-58cc-4372-a567-0e02b2c3d479"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, studioAlias).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/studios/emerald-troupe"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, studioInvalid).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1"));
  }

  @Test
  void handleUnexpectedException_studioInviteV1Paths_preservesSafeInstancesAndFallsBack() {
    var invites = new MockHttpServletRequest("POST", "/api/v1/studioInvites");
    var inspect = new MockHttpServletRequest("POST", "/api/v1/studioInvites:inspect");
    var revokeUuidV7 =
        new MockHttpServletRequest(
            "POST", "/api/v1/studioInvites/01960b6a-7e20-7c10-8000-000000000010:revoke");
    var revokeUuidV4 =
        new MockHttpServletRequest(
            "POST", "/api/v1/studioInvites/f47ac10b-58cc-4372-a567-0e02b2c3d479:revoke");
    var revokeMissingSuffix =
        new MockHttpServletRequest(
            "POST", "/api/v1/studioInvites/01960b6a-7e20-7c10-8000-000000000010");
    var revokeEmptyId = new MockHttpServletRequest("POST", "/api/v1/studioInvites/:revoke");
    var revokeTraversal =
        new MockHttpServletRequest("POST", "/api/v1/studioInvites/../evil:revoke");
    var failure = new IllegalStateException("secret-invite-db-error");

    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, invites).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/studioInvites"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, inspect).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/studioInvites:inspect"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, revokeUuidV7).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1/studioInvites/01960b6a-7e20-7c10-8000-000000000010:revoke"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, revokeUuidV4).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1"));
    assertThat(
            requireNonNull(
                    handler.handleUnexpectedException(failure, revokeMissingSuffix).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, revokeEmptyId).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1"));
    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, revokeTraversal).getBody())
                .instance())
        .isEqualTo(URI.create("/api/v1"));
  }

  @Test
  void handleUnexpectedException_studioRequestV1Paths_preservesSafeInstancesAndFallsBack() {
    assertUnexpectedInstance("/api/v1/studioRequests", "/api/v1/studioRequests");
    var cancelPath = "/api/v1/studioRequests/01960b6a-7e20-7c10-8000-000000000010:cancel";
    assertUnexpectedInstance(cancelPath, cancelPath);
    var approvePath = "/api/v1/studioRequests/01960b6a-7e20-7c10-8000-000000000010:approve";
    assertUnexpectedInstance(approvePath, approvePath);
    var rejectPath = "/api/v1/studioRequests/01960b6a-7e20-7c10-8000-000000000010:reject";
    assertUnexpectedInstance(rejectPath, rejectPath);
    assertUnexpectedInstance(
        "/api/v1/studioRequests/f47ac10b-58cc-4372-a567-0e02b2c3d479:cancel", "/api/v1");
    assertUnexpectedInstance(
        "/api/v1/studioRequests/01960b6a-7e20-7c10-8000-000000000010", "/api/v1");
    assertUnexpectedInstance(
        "/api/v1/studioRequests/01960b6a-7e20-7c10-8000-000000000010:unknown", "/api/v1");
    assertUnexpectedInstance("/api/v1/studioRequests/:reject", "/api/v1");
    assertUnexpectedInstance("/api/v1/studioRequests/../evil:approve", "/api/v1");
  }

  private void assertUnexpectedInstance(String requestPath, String expectedInstance) {
    var request = new MockHttpServletRequest("POST", requestPath);
    var failure = new IllegalStateException("secret-request-db-error");

    assertThat(
            requireNonNull(handler.handleUnexpectedException(failure, request).getBody())
                .instance())
        .isEqualTo(URI.create(expectedInstance));
  }
}
