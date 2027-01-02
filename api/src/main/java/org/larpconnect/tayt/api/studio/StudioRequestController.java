package org.larpconnect.tayt.api.studio;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Spring MVC controller exposing Google AIP-aligned {@code /api/v1/studioRequests*}
 * endpoints for {@code ADMIN_APPROVAL} Studio request submission, dual-pool requester/admin
 * listing, requester {@code :cancel}, and Instance Admin {@code :approve} and dual-reason {@code
 * :reject} moderation. Authentication, SPA CSRF, and same-origin protections are enforced upstream
 * by {@code :server}'s Spring Security {@code SecurityFilterChain}.
 */
@RestController
public final class StudioRequestController {
  /** Canonical path for submitting and listing Studio approval requests. */
  public static final String STUDIO_REQUESTS_PATH = "/api/v1/studioRequests";

  /** Canonical AIP-136 custom verb path template for requester cancellation. */
  public static final String CANCEL_STUDIO_REQUEST_PATH =
      "/api/v1/studioRequests/{studioRequest}:cancel";

  /** Canonical AIP-136 custom verb path template for Instance Admin approval. */
  public static final String APPROVE_STUDIO_REQUEST_PATH =
      "/api/v1/studioRequests/{studioRequest}:approve";

  /** Canonical AIP-136 custom verb path template for Instance Admin rejection. */
  public static final String REJECT_STUDIO_REQUEST_PATH =
      "/api/v1/studioRequests/{studioRequest}:reject";

  private final StudioRequestService studioRequestService;
  private final StudioRequestInputValidator inputValidator;
  private final StudioRequestHttpResponseFactory responseFactory;

  private StudioRequestController(
      StudioRequestService studioRequestService,
      StudioRequestInputValidator inputValidator,
      StudioRequestHttpResponseFactory responseFactory) {
    this.studioRequestService = studioRequestService;
    this.inputValidator = inputValidator;
    this.responseFactory = responseFactory;
  }

  /**
   * Creates a new {@link StudioRequestController} wired with the given service port and settings.
   */
  public static StudioRequestController create(
      StudioRequestService studioRequestService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var inputValidator = StudioRequestInputValidator.create();
    var responseFactory = StudioRequestHttpResponseFactory.create(cookieSupport);
    return create(studioRequestService, inputValidator, responseFactory);
  }

  static StudioRequestController create(
      StudioRequestService studioRequestService,
      StudioRequestInputValidator inputValidator,
      StudioRequestHttpResponseFactory responseFactory) {
    return new StudioRequestController(studioRequestService, inputValidator, responseFactory);
  }

  /**
   * Submits a new {@code StudioRequest} resource (AIP-133) returning HTTP 201 Created with {@code
   * Location: /api/v1/studioRequests/<uuidv7>}.
   */
  @PostMapping(
      path = STUDIO_REQUESTS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> createStudioRequest(
      @RequestBody CreateStudioRequestPayload body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeCreate(
        body,
        command -> executeCreateStudioRequest(command, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE));
  }

  /**
   * Lists {@code StudioRequest} resources newest-first with optional {@code mine} and {@code state}
   * filtering and AIP-158 cursor pagination.
   */
  @GetMapping(path = STUDIO_REQUESTS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> listStudioRequests(
      @RequestParam(name = "mine", required = false) @Nullable Boolean mine,
      @RequestParam(name = "state", required = false) @Nullable String state,
      @RequestParam(name = "pageSize", required = false) @Nullable Integer pageSize,
      @RequestParam(name = "pageToken", required = false) @Nullable String pageToken,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routePageRequest(
        mine,
        state,
        pageSize,
        pageToken,
        pageRequest -> executeListStudioRequests(pageRequest, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE));
  }

  /**
   * Cancels the caller's own {@code PENDING} {@code StudioRequest} identified by its canonical
   * lowercase RFC 9562 UUIDv7 (AIP-136), releasing its reserved {@code StudioAlias}.
   */
  @PostMapping(
      path = CANCEL_STUDIO_REQUEST_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> cancelStudioRequest(
      @PathVariable("studioRequest") String studioRequest,
      @RequestBody(required = false) @Nullable StudioRequestActionPayload body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeRequestId(
        studioRequest,
        studioRequestId -> executeCancelStudioRequest(studioRequestId, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE));
  }

  /**
   * Unconditionally approves a {@code PENDING} {@code StudioRequest} into an active Studio
   * (AIP-136, Instance Admin only).
   */
  @PostMapping(
      path = APPROVE_STUDIO_REQUEST_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> approveStudioRequest(
      @PathVariable("studioRequest") String studioRequest,
      @RequestBody(required = false) @Nullable StudioRequestActionPayload body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeRequestId(
        studioRequest,
        studioRequestId -> executeApproveStudioRequest(studioRequestId, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE));
  }

  /**
   * Rejects a {@code PENDING} {@code StudioRequest} with optional requester-visible {@code
   * sharedReason} and admin-only {@code privateReason} (AIP-136, Instance Admin only). Accepts an
   * omitted empty HTTP body, {@code {}}, or {@code { sharedReason, privateReason }}.
   */
  @PostMapping(
      path = REJECT_STUDIO_REQUEST_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> rejectStudioRequest(
      @PathVariable("studioRequest") String studioRequest,
      @RequestBody(required = false) @Nullable RejectStudioRequestPayload body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeReject(
        studioRequest,
        body,
        (studioRequestId, command) ->
            executeRejectStudioRequest(studioRequestId, command, principal),
        responseFactory::badRequest);
  }

  private ResponseEntity<?> executeCreateStudioRequest(
      CreateStudioRequestCommand command, TaytAuthenticatedPrincipal principal) {
    var result = studioRequestService.createStudioRequest(principal, command);
    return responseFactory.createStudioRequestResponse(
        result, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE);
  }

  private ResponseEntity<?> executeListStudioRequests(
      StudioRequestPageRequest pageRequest, TaytAuthenticatedPrincipal principal) {
    var result = studioRequestService.listStudioRequests(principal, pageRequest);
    return responseFactory.listStudioRequestsResponse(
        result, StudioValidationSupport.STUDIO_REQUESTS_INSTANCE);
  }

  private ResponseEntity<?> executeCancelStudioRequest(
      StudioRequestId studioRequestId, TaytAuthenticatedPrincipal principal) {
    var result = studioRequestService.cancelStudioRequest(principal, studioRequestId);
    return responseFactory.cancelStudioRequestResponse(
        result, StudioValidationSupport.cancelRequestInstance(studioRequestId));
  }

  private ResponseEntity<?> executeApproveStudioRequest(
      StudioRequestId studioRequestId, TaytAuthenticatedPrincipal principal) {
    var result = studioRequestService.approveStudioRequest(principal, studioRequestId);
    return responseFactory.approveStudioRequestResponse(
        result, StudioValidationSupport.approveRequestInstance(studioRequestId));
  }

  private ResponseEntity<?> executeRejectStudioRequest(
      StudioRequestId studioRequestId,
      RejectStudioRequestCommand command,
      TaytAuthenticatedPrincipal principal) {
    var result = studioRequestService.rejectStudioRequest(principal, studioRequestId, command);
    return responseFactory.rejectStudioRequestResponse(
        result, StudioValidationSupport.rejectRequestInstance(studioRequestId));
  }
}
