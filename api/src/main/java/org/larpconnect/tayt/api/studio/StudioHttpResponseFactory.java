package org.larpconnect.tayt.api.studio;

import java.net.URI;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Pure HTTP response mapper converting {@link StudioService} sealed outcomes into
 * OpenAPI-conformant {@link ResponseEntity} instances with explicit RFC 9457 {@code instance} URIs,
 * {@code Cache-Control: no-store}, {@code Location} headers on HTTP 201, and optional stale-cookie
 * clearing on HTTP 401.
 */
final class StudioHttpResponseFactory {
  private final SessionCookieSupport cookieSupport;

  private StudioHttpResponseFactory(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static StudioHttpResponseFactory create(SessionCookieSupport cookieSupport) {
    return new StudioHttpResponseFactory(cookieSupport);
  }

  ResponseEntity<?> createStudioResponse(CreateStudioResult result, URI instance) {
    return switch (result) {
      case CreateStudioResult.Created(var studio) -> createdJson(studio);
      case CreateStudioResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case CreateStudioResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case CreateStudioResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
      case CreateStudioResult.NotFound(var detail) ->
          problem(HttpStatus.NOT_FOUND, detail, instance);
      case CreateStudioResult.Conflict(var detail) ->
          problem(HttpStatus.CONFLICT, detail, instance);
    };
  }

  ResponseEntity<?> listStudiosResponse(ListStudiosResult result, URI instance) {
    return switch (result) {
      case ListStudiosResult.Success(var response) -> okJson(response);
      case ListStudiosResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case ListStudiosResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
    };
  }

  ResponseEntity<?> getStudioResponse(GetStudioResult result, URI instance) {
    return switch (result) {
      case GetStudioResult.Found(var studio) -> okJson(studio);
      case GetStudioResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case GetStudioResult.NotFound(var detail) -> problem(HttpStatus.NOT_FOUND, detail, instance);
    };
  }

  ResponseEntity<AuthProblemResponse> badRequest(String detail, URI instance) {
    return problem(HttpStatus.BAD_REQUEST, detail, instance);
  }

  private static ResponseEntity<StudioResponse> createdJson(StudioResponse studio) {
    return ResponseEntity.created(studio.locationUri())
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noStore())
        .body(studio);
  }

  private static <T> ResponseEntity<T> okJson(T body) {
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noStore())
        .body(body);
  }

  private ResponseEntity<AuthProblemResponse> unauthorized(
      String detail, boolean clearCookie, URI instance) {
    var payload =
        new AuthProblemResponse(
            AuthProblemResponse.ABOUT_BLANK_TYPE,
            HttpStatus.UNAUTHORIZED.getReasonPhrase(),
            HttpStatus.UNAUTHORIZED.value(),
            detail,
            instance);
    var builder =
        ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .cacheControl(CacheControl.noStore());
    if (clearCookie) {
      builder.header(HttpHeaders.SET_COOKIE, cookieSupport.formatClearSessionCookie());
    }
    return builder.body(payload);
  }

  private static ResponseEntity<AuthProblemResponse> problem(
      HttpStatus status, String detail, URI instance) {
    var payload =
        new AuthProblemResponse(
            AuthProblemResponse.ABOUT_BLANK_TYPE,
            status.getReasonPhrase(),
            status.value(),
            detail,
            instance);
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }
}
