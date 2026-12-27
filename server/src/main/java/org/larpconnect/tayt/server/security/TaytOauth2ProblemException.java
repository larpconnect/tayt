package org.larpconnect.tayt.server.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;

/**
 * {@link OAuth2AuthenticationException} carrying an explicit OpenAPI HTTP status ({@code 400},
 * {@code 401}, {@code 409}, or {@code 503}) and safe client-facing RFC 9457 {@code detail} string
 * rendered by {@link TaytOauth2AuthenticationFailureHandler}.
 */
final class TaytOauth2ProblemException extends OAuth2AuthenticationException {
  private static final long serialVersionUID = 1L;

  private final HttpStatus status;
  private final String detail;

  private TaytOauth2ProblemException(OAuth2Error error, HttpStatus status, String detail) {
    super(error, detail);
    this.status = status;
    this.detail = detail;
  }

  static TaytOauth2ProblemException badRequest(String detail) {
    return create("tayt_bad_request", HttpStatus.BAD_REQUEST, detail);
  }

  static TaytOauth2ProblemException unauthorized(String detail) {
    return create("tayt_unauthorized", HttpStatus.UNAUTHORIZED, detail);
  }

  static TaytOauth2ProblemException conflict(String detail) {
    return create("tayt_email_conflict", HttpStatus.CONFLICT, detail);
  }

  static TaytOauth2ProblemException serviceUnavailable(String detail) {
    return create("tayt_service_unavailable", HttpStatus.SERVICE_UNAVAILABLE, detail);
  }

  private static TaytOauth2ProblemException create(
      String errorCode, HttpStatus status, String detail) {
    return new TaytOauth2ProblemException(createError(errorCode, detail), status, detail);
  }

  private static OAuth2Error createError(String errorCode, String detail) {
    return new OAuth2Error(errorCode, detail, null);
  }

  HttpStatus status() {
    return status;
  }

  String detail() {
    return detail;
  }
}
