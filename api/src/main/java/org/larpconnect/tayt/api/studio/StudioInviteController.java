package org.larpconnect.tayt.api.studio;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.StudioInviteId;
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
 * Public Spring MVC controller exposing Google AIP-aligned {@code /api/v1/studioInvites*} endpoints
 * for Instance Admin invite minting, paginated listing, idempotent revocation, and authenticated
 * non-PII preflight inspection. Authentication, SPA CSRF, and same-origin protections are enforced
 * upstream by {@code :server}'s Spring Security {@code SecurityFilterChain}.
 */
@RestController
public final class StudioInviteController {
  /** Canonical path for creating and listing Studio invites. */
  public static final String STUDIO_INVITES_PATH = "/api/v1/studioInvites";

  /** Canonical AIP-136 custom verb path for non-PII invite preflight inspection. */
  public static final String INSPECT_STUDIO_INVITE_PATH = "/api/v1/studioInvites:inspect";

  /** Canonical AIP-136 custom verb path template for idempotent Studio invite revocation. */
  public static final String REVOKE_STUDIO_INVITE_PATH =
      "/api/v1/studioInvites/{studioInvite}:revoke";

  private final StudioInviteService studioInviteService;
  private final StudioInviteInputValidator inputValidator;
  private final StudioInviteHttpResponseFactory responseFactory;

  private StudioInviteController(
      StudioInviteService studioInviteService,
      StudioInviteInputValidator inputValidator,
      StudioInviteHttpResponseFactory responseFactory) {
    this.studioInviteService = studioInviteService;
    this.inputValidator = inputValidator;
    this.responseFactory = responseFactory;
  }

  /**
   * Creates a new {@link StudioInviteController} wired with the given service port and settings.
   */
  public static StudioInviteController create(
      StudioInviteService studioInviteService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var inputValidator = StudioInviteInputValidator.create();
    var responseFactory = StudioInviteHttpResponseFactory.create(cookieSupport);
    return create(studioInviteService, inputValidator, responseFactory);
  }

  static StudioInviteController create(
      StudioInviteService studioInviteService,
      StudioInviteInputValidator inputValidator,
      StudioInviteHttpResponseFactory responseFactory) {
    return new StudioInviteController(studioInviteService, inputValidator, responseFactory);
  }

  /**
   * Mints a single-use {@code StudioInvite} resource (AIP-133, Instance Admin only) returning HTTP
   * 201 Created with {@code Location} header and the one-time raw {@code inviteToken}.
   */
  @PostMapping(
      path = STUDIO_INVITES_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> createStudioInvite(
      @RequestBody CreateStudioInviteRequest body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeCreate(
        body,
        command -> executeCreateStudioInvite(command, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_INVITES_INSTANCE));
  }

  /**
   * Lists {@code StudioInvite} audit projections newest-first with AIP-158 cursor pagination
   * (Instance Admin only).
   */
  @GetMapping(path = STUDIO_INVITES_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> listStudioInvites(
      @RequestParam(name = "pageSize", required = false) @Nullable Integer pageSize,
      @RequestParam(name = "pageToken", required = false) @Nullable String pageToken,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routePageRequest(
        pageSize,
        pageToken,
        pageRequest -> executeListStudioInvites(pageRequest, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_INVITES_INSTANCE));
  }

  /**
   * Preflight-inspects a candidate Studio magic-link invite token for the authenticated User
   * without consuming it or returning PII (AIP-136).
   */
  @PostMapping(
      path = INSPECT_STUDIO_INVITE_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> inspectStudioInvite(
      @RequestBody InspectStudioInviteRequest body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeInspect(
        body,
        command -> executeInspectStudioInvite(command, principal),
        detail ->
            responseFactory.badRequest(
                detail, StudioValidationSupport.INSPECT_STUDIO_INVITE_INSTANCE));
  }

  /**
   * Idempotently revokes an unredeemed {@code StudioInvite} identified by its canonical lowercase
   * RFC 9562 UUIDv7 (AIP-136, Instance Admin only). Accepts an omitted empty HTTP body or a closed
   * empty JSON object ({@code {}}) with {@code Content-Type: application/json}, while rejecting
   * unknown properties, malformed JSON, non-object bodies, and oversized chunked payloads.
   */
  @PostMapping(
      path = REVOKE_STUDIO_INVITE_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> revokeStudioInvite(
      @PathVariable("studioInvite") String studioInvite,
      @RequestBody(required = false) @Nullable RevokeStudioInviteRequest body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeInviteId(
        studioInvite,
        studioInviteId -> executeRevokeStudioInvite(studioInviteId, principal),
        detail ->
            responseFactory.badRequest(detail, StudioValidationSupport.STUDIO_INVITES_INSTANCE));
  }

  private ResponseEntity<?> executeCreateStudioInvite(
      CreateStudioInviteCommand command, TaytAuthenticatedPrincipal principal) {
    var result = studioInviteService.createStudioInvite(principal, command);
    return responseFactory.createStudioInviteResponse(
        result, StudioValidationSupport.STUDIO_INVITES_INSTANCE);
  }

  private ResponseEntity<?> executeListStudioInvites(
      StudioInvitePageRequest pageRequest, TaytAuthenticatedPrincipal principal) {
    var result = studioInviteService.listStudioInvites(principal, pageRequest);
    return responseFactory.listStudioInvitesResponse(
        result, StudioValidationSupport.STUDIO_INVITES_INSTANCE);
  }

  private ResponseEntity<?> executeInspectStudioInvite(
      InspectStudioInviteCommand command, TaytAuthenticatedPrincipal principal) {
    var result = studioInviteService.inspectStudioInvite(principal, command);
    return responseFactory.inspectStudioInviteResponse(
        result, StudioValidationSupport.INSPECT_STUDIO_INVITE_INSTANCE);
  }

  private ResponseEntity<?> executeRevokeStudioInvite(
      StudioInviteId studioInviteId, TaytAuthenticatedPrincipal principal) {
    var result = studioInviteService.revokeStudioInvite(principal, studioInviteId);
    return responseFactory.revokeStudioInviteResponse(
        result, StudioValidationSupport.revokeInviteInstance(studioInviteId));
  }
}
