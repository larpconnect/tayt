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
 * Pure HTTP response mapper converting {@link StudioRequestService} sealed outcomes into
 * OpenAPI-conformant {@link ResponseEntity} instances with explicit RFC 9457 {@code instance} URIs,
 * {@code Cache-Control: no-store}, {@code Location} headers on HTTP 201, and optional stale-cookie
 * clearing on HTTP 401.
 */
final class StudioRequestHttpResponseFactory {
  private final SessionCookieSupport cookieSupport;

  private StudioRequestHttpResponseFactory(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static StudioRequestHttpResponseFactory create(SessionCookieSupport cookieSupport) {
    return new StudioRequestHttpResponseFactory(cookieSupport);
  }

  ResponseEntity<?> createStudioRequestResponse(CreateStudioRequestResult result, URI instance) {
    return switch (result) {
      case CreateStudioRequestResult.Created(var studioRequest) -> createdJson(studioRequest);
      case CreateStudioRequestResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case CreateStudioRequestResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case CreateStudioRequestResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
      case CreateStudioRequestResult.Conflict(var detail) ->
          problem(HttpStatus.CONFLICT, detail, instance);
    };
  }

  ResponseEntity<?> listStudioRequestsResponse(ListStudioRequestsResult result, URI instance) {
    return switch (result) {
      case ListStudioRequestsResult.Success(var response) -> okJson(response);
      case ListStudioRequestsResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case ListStudioRequestsResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case ListStudioRequestsResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
    };
  }

  ResponseEntity<?> cancelStudioRequestResponse(CancelStudioRequestResult result, URI instance) {
    return switch (result) {
      case CancelStudioRequestResult.Cancelled(var studioRequest) -> okJson(studioRequest);
      case CancelStudioRequestResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case CancelStudioRequestResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
      case CancelStudioRequestResult.NotFound(var detail) ->
          problem(HttpStatus.NOT_FOUND, detail, instance);
      case CancelStudioRequestResult.Conflict(var detail) ->
          problem(HttpStatus.CONFLICT, detail, instance);
    };
  }

  ResponseEntity<?> approveStudioRequestResponse(ApproveStudioRequestResult result, URI instance) {
    return switch (result) {
      case ApproveStudioRequestResult.Approved(var studioRequest) -> okJson(studioRequest);
      case ApproveStudioRequestResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case ApproveStudioRequestResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
      case ApproveStudioRequestResult.NotFound(var detail) ->
          problem(HttpStatus.NOT_FOUND, detail, instance);
      case ApproveStudioRequestResult.Conflict(var detail) ->
          problem(HttpStatus.CONFLICT, detail, instance);
    };
  }

  ResponseEntity<?> rejectStudioRequestResponse(RejectStudioRequestResult result, URI instance) {
    return switch (result) {
      case RejectStudioRequestResult.Rejected(var studioRequest) -> okJson(studioRequest);
      case RejectStudioRequestResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case RejectStudioRequestResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case RejectStudioRequestResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
      case RejectStudioRequestResult.NotFound(var detail) ->
          problem(HttpStatus.NOT_FOUND, detail, instance);
      case RejectStudioRequestResult.Conflict(var detail) ->
          problem(HttpStatus.CONFLICT, detail, instance);
    };
  }

  ResponseEntity<AuthProblemResponse> badRequest(String detail, URI instance) {
    return problem(HttpStatus.BAD_REQUEST, detail, instance);
  }

  private static ResponseEntity<StudioRequest> createdJson(StudioRequest studioRequest) {
    return ResponseEntity.created(studioRequest.locationUri())
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noStore())
        .body(studioRequest);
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
