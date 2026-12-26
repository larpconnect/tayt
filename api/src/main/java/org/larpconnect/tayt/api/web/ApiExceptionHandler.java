package org.larpconnect.tayt.api.web;

import com.google.common.collect.ImmutableMap;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.function.Consumer;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Fail-closed RFC 9457 exception handler scoped to {@link AuthController} preserving Spring MVC
 * {@link ErrorResponse} client errors, converting concurrency rejections to HTTP 503 with {@code
 * Retry-After}, and converting unexpected failures to HTTP 500 without leaking diagnostics.
 */
@RestControllerAdvice(assignableTypes = {AuthController.class})
public final class ApiExceptionHandler {
  private static final URI ABOUT_BLANK_TYPE = URI.create("about:blank");
  private static final URI FALLBACK_INSTANCE = URI.create("/api/auth");
  private static final ImmutableMap<String, URI> KNOWN_AUTH_INSTANCES =
      ImmutableMap.of(
          AuthController.SESSION_PATH, URI.create(AuthController.SESSION_PATH),
          AuthController.GOOGLE_LOGIN_PATH, URI.create(AuthController.GOOGLE_LOGIN_PATH),
          AuthController.GOOGLE_CALLBACK_PATH, URI.create(AuthController.GOOGLE_CALLBACK_PATH),
          AuthController.LOGOUT_PATH, URI.create(AuthController.LOGOUT_PATH));
  private static final String RETRY_AFTER_SECONDS = "1";
  private static final String BUSY_DETAIL =
      "Authentication service is temporarily busy; please retry";
  private static final String BAD_REQUEST_DETAIL = "Request could not be parsed or bound";
  private static final String CLIENT_ERROR_TITLE = "Request Error";
  private static final String INTERNAL_ERROR_DETAIL = "An unexpected internal error occurred";

  private final Logger logger = LoggerFactory.getLogger(ApiExceptionHandler.class);

  private ApiExceptionHandler() {}

  /** Creates a new {@link ApiExceptionHandler}. */
  public static ApiExceptionHandler create() {
    return new ApiExceptionHandler();
  }

  /**
   * Preserves Spring MVC {@link ErrorResponse} statuses (such as 400, 405, 406, 413, 415) with a
   * closed RFC 9457 {@link AuthProblemResponse} and {@code Cache-Control: no-store} without
   * emitting spurious {@code ERROR} logs.
   */
  @ExceptionHandler({
    ErrorResponseException.class,
    HttpRequestMethodNotSupportedException.class,
    HttpMediaTypeNotSupportedException.class,
    HttpMediaTypeNotAcceptableException.class,
    ServletRequestBindingException.class,
    MissingServletRequestPartException.class,
    MethodArgumentNotValidException.class,
    HandlerMethodValidationException.class,
    MaxUploadSizeExceededException.class
  })
  public ResponseEntity<AuthProblemResponse> handleErrorResponse(
      ErrorResponse ex, HttpServletRequest request) {
    var statusCode = ex.getStatusCode();
    var instance = resolveSafeInstance(request);
    logger.debug(
        "event=auth.request.client_error status={} path={} exception={}",
        statusCode.value(),
        instance,
        ex.getClass().getSimpleName());
    var resolved = HttpStatus.resolve(statusCode.value());
    var title = resolved != null ? resolved.getReasonPhrase() : CLIENT_ERROR_TITLE;
    return buildProblemResponse(
        statusCode, title, title, instance, headers -> headers.addAll(ex.getHeaders()));
  }

  /** Maps Spring MVC message-reading and type-mismatch failures to HTTP 400 ProblemDetail. */
  @ExceptionHandler({HttpMessageNotReadableException.class, TypeMismatchException.class})
  public ResponseEntity<AuthProblemResponse> handleBadRequest(
      Exception ex, HttpServletRequest request) {
    var instance = resolveSafeInstance(request);
    logger.debug(
        "event=auth.request.client_error status=400 path={} exception={}",
        instance,
        ex.getClass().getSimpleName());
    return buildProblemResponse(
        HttpStatus.BAD_REQUEST,
        HttpStatus.BAD_REQUEST.getReasonPhrase(),
        BAD_REQUEST_DETAIL,
        instance,
        headers -> {});
  }

  /**
   * Maps Spring resilience concurrency rejections to HTTP 503 {@code application/problem+json} with
   * a {@code Retry-After} hint.
   */
  @ExceptionHandler(InvocationRejectedException.class)
  public ResponseEntity<AuthProblemResponse> handleInvocationRejected(HttpServletRequest request) {
    var instance = resolveSafeInstance(request);
    logger.warn("event=auth.request.rejected reason=concurrency_limit path={}", instance);
    return buildProblemResponse(
        HttpStatus.SERVICE_UNAVAILABLE,
        HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(),
        BUSY_DETAIL,
        instance,
        headers -> headers.set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS));
  }

  /**
   * Fail-closed catch-all for unexpected {@link AuthController} failures after Spring MVC {@link
   * ErrorResponse} and resilience exceptions are handled, ensuring internal diagnostics and stack
   * traces never leak to HTTP clients.
   */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<AuthProblemResponse> handleUnexpectedException(
      Exception ex, HttpServletRequest request) {
    var instance = resolveSafeInstance(request);
    logger.error(
        "event=auth.request.failed path={} exception={}",
        instance,
        ex.getClass().getSimpleName(),
        ex);
    return buildProblemResponse(
        HttpStatus.INTERNAL_SERVER_ERROR,
        HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase(),
        INTERNAL_ERROR_DETAIL,
        instance,
        headers -> {});
  }

  private static URI resolveSafeInstance(HttpServletRequest request) {
    var uri = request.getRequestURI();
    return uri == null
        ? FALLBACK_INSTANCE
        : KNOWN_AUTH_INSTANCES.getOrDefault(uri, FALLBACK_INSTANCE);
  }

  private static ResponseEntity<AuthProblemResponse> buildProblemResponse(
      HttpStatusCode statusCode,
      String title,
      String detail,
      URI instance,
      Consumer<HttpHeaders> headerCustomizer) {
    var payload =
        new AuthProblemResponse(ABOUT_BLANK_TYPE, title, statusCode.value(), detail, instance);
    return ResponseEntity.status(statusCode)
        .headers(headerCustomizer)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }
}
