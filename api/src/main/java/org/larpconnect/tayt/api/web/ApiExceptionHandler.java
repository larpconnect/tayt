package org.larpconnect.tayt.api.web;

import jakarta.servlet.http.HttpServletRequest;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.api.profile.ProfileController;
import org.larpconnect.tayt.api.profile.PronounPresetController;
import org.larpconnect.tayt.api.studio.StudioController;
import org.larpconnect.tayt.api.studio.StudioInviteController;
import org.larpconnect.tayt.api.studio.StudioRequestController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.security.core.context.SecurityContextHolder;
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
 * Fail-closed RFC 9457 exception handler scoped to {@link AuthController}, {@link
 * ProfileController}, {@link PronounPresetController}, {@link StudioController}, {@link
 * StudioInviteController}, and {@link StudioRequestController}, preserving Spring MVC {@link
 * ErrorResponse} client errors, mapping bounded body-size violations to HTTP 413, converting
 * concurrency rejections to HTTP 503 with {@code Retry-After}, and converting unexpected failures
 * to HTTP 500 without leaking diagnostics.
 */
@RestControllerAdvice(
    assignableTypes = {
      AuthController.class,
      ProfileController.class,
      PronounPresetController.class,
      StudioController.class,
      StudioInviteController.class,
      StudioRequestController.class
    })
public final class ApiExceptionHandler {
  static final String BUSY_DETAIL = "Service is temporarily busy; please retry";

  private static final String RETRY_AFTER_SECONDS = "1";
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
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    logger.debug(
        "event=api.request.client_error status={} path={} exception={}",
        statusCode.value(),
        instance,
        ex.getClass().getSimpleName());
    var resolved = HttpStatus.resolve(statusCode.value());
    var title = resolved != null ? resolved.getReasonPhrase() : CLIENT_ERROR_TITLE;
    return ApiProblemSupport.buildProblemResponse(
        statusCode, title, title, instance, headers -> headers.addAll(ex.getHeaders()));
  }

  /** Maps bounded request body size violations directly to HTTP 413 {@code ProblemDetail}. */
  @ExceptionHandler(PayloadTooLargeException.class)
  public ResponseEntity<AuthProblemResponse> handlePayloadTooLarge(HttpServletRequest request) {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    logger.warn("event=api.request.rejected reason=payload_too_large path={}", instance);
    return ApiProblemSupport.buildProblemResponse(
        HttpStatus.CONTENT_TOO_LARGE,
        HttpStatus.CONTENT_TOO_LARGE.getReasonPhrase(),
        ApiProblemSupport.PAYLOAD_TOO_LARGE_DETAIL,
        instance,
        headers -> {});
  }

  /**
   * Maps Spring MVC message-reading and type-mismatch failures to HTTP 400 ProblemDetail, or HTTP
   * 413 when {@link HttpMessageNotReadableException} wraps a {@link PayloadTooLargeException}.
   */
  @ExceptionHandler({HttpMessageNotReadableException.class, TypeMismatchException.class})
  public ResponseEntity<AuthProblemResponse> handleBadRequest(
      Exception ex, HttpServletRequest request) {
    if (ApiProblemSupport.hasPayloadTooLargeCause(ex)) {
      return handlePayloadTooLarge(request);
    }
    return buildBadRequestProblem(ex, request);
  }

  /**
   * Maps Spring resilience concurrency rejections to HTTP 503 {@code application/problem+json} with
   * a {@code Retry-After} hint.
   */
  @ExceptionHandler(InvocationRejectedException.class)
  public ResponseEntity<AuthProblemResponse> handleInvocationRejected(HttpServletRequest request) {
    SecurityContextHolder.clearContext();
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    logger.warn("event=api.request.rejected reason=concurrency_limit path={}", instance);
    return ApiProblemSupport.buildProblemResponse(
        HttpStatus.SERVICE_UNAVAILABLE,
        HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(),
        BUSY_DETAIL,
        instance,
        headers -> headers.set(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS));
  }

  /**
   * Fail-closed catch-all for unexpected controller failures after Spring MVC {@link ErrorResponse}
   * and resilience exceptions are handled, ensuring internal diagnostics and stack traces never
   * leak to HTTP clients.
   */
  @ExceptionHandler(Exception.class)
  public ResponseEntity<AuthProblemResponse> handleUnexpectedException(
      Exception ex, HttpServletRequest request) {
    SecurityContextHolder.clearContext();
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    logger.error(
        "event=api.request.failed path={} exception={}",
        instance,
        ex.getClass().getSimpleName(),
        ex);
    return ApiProblemSupport.buildProblemResponse(
        HttpStatus.INTERNAL_SERVER_ERROR,
        HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase(),
        INTERNAL_ERROR_DETAIL,
        instance,
        headers -> {});
  }

  private ResponseEntity<AuthProblemResponse> buildBadRequestProblem(
      Exception ex, HttpServletRequest request) {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    logger.debug(
        "event=api.request.client_error status=400 path={} exception={}",
        instance,
        ex.getClass().getSimpleName());
    return ApiProblemSupport.buildProblemResponse(
        HttpStatus.BAD_REQUEST,
        HttpStatus.BAD_REQUEST.getReasonPhrase(),
        BAD_REQUEST_DETAIL,
        instance,
        headers -> {});
  }
}
