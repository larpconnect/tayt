package org.larpconnect.tayt.api.profile;

import java.net.URI;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Pure HTTP response mapper converting {@link ProfileService} and {@link PronounPresetService}
 * sealed outcomes into OpenAPI-conformant {@link ResponseEntity} instances with explicit RFC 9457
 * {@code instance} URIs, {@code Cache-Control: no-store}, and optional stale-cookie clearing on
 * HTTP 401.
 */
final class ProfileHttpResponseFactory {
  static final URI ABOUT_BLANK_TYPE = URI.create("about:blank");

  private final SessionCookieSupport cookieSupport;

  private ProfileHttpResponseFactory(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static ProfileHttpResponseFactory create(SessionCookieSupport cookieSupport) {
    return new ProfileHttpResponseFactory(cookieSupport);
  }

  ResponseEntity<?> profileResponse(ProfileResult result, URI instance) {
    return switch (result) {
      case ProfileResult.Found(var profile) -> okJson(profile);
      case ProfileResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case ProfileResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case ProfileResult.Forbidden(var detail) -> problem(HttpStatus.FORBIDDEN, detail, instance);
    };
  }

  ResponseEntity<?> completeOnboardingResponse(CompleteOnboardingResult result, URI instance) {
    return switch (result) {
      case CompleteOnboardingResult.Completed(var response) -> okJson(response);
      case CompleteOnboardingResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case CompleteOnboardingResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case CompleteOnboardingResult.Forbidden(var detail) ->
          problem(HttpStatus.FORBIDDEN, detail, instance);
    };
  }

  ResponseEntity<?> listPronounPresetsResponse(ListPronounPresetsResult result, URI instance) {
    return switch (result) {
      case ListPronounPresetsResult.Success(var response) -> okJson(response);
      case ListPronounPresetsResult.BadRequest(var detail) ->
          problem(HttpStatus.BAD_REQUEST, detail, instance);
      case ListPronounPresetsResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
    };
  }

  ResponseEntity<?> getPronounPresetResponse(GetPronounPresetResult result, URI instance) {
    return switch (result) {
      case GetPronounPresetResult.Found(var preset) -> okJson(preset);
      case GetPronounPresetResult.Unauthorized(var detail, var clearCookie) ->
          unauthorized(detail, clearCookie, instance);
      case GetPronounPresetResult.NotFound(var detail) ->
          problem(HttpStatus.NOT_FOUND, detail, instance);
    };
  }

  ResponseEntity<AuthProblemResponse> badRequest(String detail, URI instance) {
    return problem(HttpStatus.BAD_REQUEST, detail, instance);
  }

  ResponseEntity<AuthProblemResponse> forbidden(String detail, URI instance) {
    return problem(HttpStatus.FORBIDDEN, detail, instance);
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
            ABOUT_BLANK_TYPE,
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
            ABOUT_BLANK_TYPE, status.getReasonPhrase(), status.value(), detail, instance);
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }
}
