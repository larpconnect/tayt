package org.larpconnect.tayt.api.web;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthController;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;

final class ApiExceptionHandlerTest {
  private final ApiExceptionHandler handler = ApiExceptionHandler.create();

  @Test
  void handleInvocationRejected_knownAuthPath_returns503WithRetryAfterAndExplicitInstance() {
    var request = new MockHttpServletRequest("GET", AuthController.GOOGLE_LOGIN_PATH);

    var response = handler.handleInvocationRejected(request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(body.status()).isEqualTo(503);
    assertThat(body.instance()).isEqualTo(URI.create(AuthController.GOOGLE_LOGIN_PATH));
  }

  @Test
  void handleErrorResponse_methodNotAllowed_preserves405AndAllowHeader() {
    var request = new MockHttpServletRequest("GET", AuthController.LOGOUT_PATH);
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
    assertThat(body.instance()).isEqualTo(URI.create(AuthController.LOGOUT_PATH));
  }

  @Test
  void handleErrorResponse_notAcceptableAndBindingFailure_preserve4xxStatuses() {
    var sessionRequest = new MockHttpServletRequest("GET", AuthController.SESSION_PATH);
    var callbackRequest = new MockHttpServletRequest("GET", AuthController.GOOGLE_CALLBACK_PATH);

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
    var request = new MockHttpServletRequest("GET", AuthController.GOOGLE_CALLBACK_PATH);
    var exception = new TypeMismatchException("bad-value", Integer.class);

    var response = handler.handleBadRequest(exception, request);
    var body = requireNonNull(response.getBody());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(body.status()).isEqualTo(400);
    assertThat(body.instance()).isEqualTo(URI.create(AuthController.GOOGLE_CALLBACK_PATH));
  }

  @Test
  void handleUnexpectedException_knownUnknownAndNullPaths_returnsGeneric500WithoutLeakingDetails() {
    var knownRequest = new MockHttpServletRequest("GET", AuthController.GOOGLE_CALLBACK_PATH);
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
    assertThat(knownBody.instance()).isEqualTo(URI.create(AuthController.GOOGLE_CALLBACK_PATH));
    assertThat(knownBody.detail()).doesNotContain("secret-sql-error").doesNotContain("password");
    assertThat(unknownBody.instance()).isEqualTo(URI.create("/api/auth"));
    assertThat(nullUriBody.instance()).isEqualTo(URI.create("/api/auth"));
  }
}
