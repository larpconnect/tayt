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
 * Pure HTTP response mapper converting {@link StudioInviteService} sealed outcomes into
 * OpenAPI-conformant {@link ResponseEntity} instances with explicit RFC 9457 {@code instance} URIs,
 * {@code Cache-Control: no-store}, {@code Location} headers on HTTP 201, and optional stale-cookie
 * clearing on HTTP 401.
 */
final class StudioInviteHttpResponseFactory {
  private final SessionCookieSupport cookieSupport;

  private StudioInviteHttpResponseFactory(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static StudioInviteHttpResponseFactory create(SessionCookieSupport cookieSupport) {
    return new StudioInviteHttpResponseFactory(cookieSupport);
  }

  ResponseEntity<?> createStudioInviteResponse(CreateStudioInviteResult result, URI instance) {
    return switch (result) {
      case CreateStudioInviteResult.Created(var response) -> createdJson(response);
      case CreateStudioInviteResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case CreateStudioInviteResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case CreateStudioInviteResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
    };
  }

  ResponseEntity<?> listStudioInvitesResponse(ListStudioInvitesResult result, URI instance) {
    return switch (result) {
      case ListStudioInvitesResult.Success(var response) -> okJson(response);
      case ListStudioInvitesResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case ListStudioInvitesResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case ListStudioInvitesResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
    };
  }

  ResponseEntity<?> revokeStudioInviteResponse(RevokeStudioInviteResult result, URI instance) {
    return switch (result) {
      case RevokeStudioInviteResult.Revoked(var studioInvite) -> okJson(studioInvite);
      case RevokeStudioInviteResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case RevokeStudioInviteResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
      case RevokeStudioInviteResult.NotFound(var detail) ->
          problem(HttpStatus.NOT_FOUND, detail, instance);
      case RevokeStudioInviteResult.Conflict(var detail) ->
          problem(HttpStatus.CONFLICT, detail, instance);
    };
  }

  ResponseEntity<?> inspectStudioInviteResponse(InspectStudioInviteResult result, URI instance) {
    return switch (result) {
      case InspectStudioInviteResult.Inspected(var response) -> okJson(response);
      case InspectStudioInviteResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case InspectStudioInviteResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
    };
  }

  ResponseEntity<AuthProblemResponse> badRequest(String detail, URI instance) {
    return problem(HttpStatus.BAD_REQUEST, detail, instance);
  }

  private static ResponseEntity<CreateStudioInviteResponse> createdJson(
      CreateStudioInviteResponse response) {
    return ResponseEntity.created(response.studioInvite().locationUri())
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noStore())
        .body(response);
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
