package org.larpconnect.tayt.api.studio;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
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
 * Public Spring MVC controller exposing Google AIP-aligned {@code /api/v1/studios} Studio creation,
 * paginated directory/owned listing, and dual UUIDv4 {@code public_id} / non-UUID {@code
 * StudioAlias} retrieval endpoints. Authentication, SPA CSRF, and same-origin protections are
 * enforced upstream by {@code :server}'s Spring Security {@code SecurityFilterChain}.
 */
@RestController
public final class StudioController {
  /** Canonical path for creating and listing Studios. */
  public static final String STUDIOS_PATH = "/api/v1/studios";

  /**
   * Canonical path template for retrieving a single Studio by UUIDv4 {@code public_id} or non-UUID
   * {@code StudioAlias}.
   */
  public static final String STUDIO_PATH = "/api/v1/studios/{studio}";

  private final StudioService studioService;
  private final StudioInputValidator inputValidator;
  private final StudioHttpResponseFactory responseFactory;

  private StudioController(
      StudioService studioService,
      StudioInputValidator inputValidator,
      StudioHttpResponseFactory responseFactory) {
    this.studioService = studioService;
    this.inputValidator = inputValidator;
    this.responseFactory = responseFactory;
  }

  /** Creates a new {@link StudioController} wired with the given service port and settings. */
  public static StudioController create(StudioService studioService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var inputValidator = StudioInputValidator.create();
    var responseFactory = StudioHttpResponseFactory.create(cookieSupport);
    return create(studioService, inputValidator, responseFactory);
  }

  static StudioController create(
      StudioService studioService,
      StudioInputValidator inputValidator,
      StudioHttpResponseFactory responseFactory) {
    return new StudioController(studioService, inputValidator, responseFactory);
  }

  /** Creates a new multi-tenant {@code Studio} resource (AIP-133) returning HTTP 201 Created. */
  @PostMapping(
      path = STUDIOS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> createStudio(
      @RequestBody CreateStudioRequest body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeCreate(
        body,
        command -> executeCreateStudio(command, principal),
        detail -> responseFactory.badRequest(detail, StudioValidationSupport.STUDIOS_INSTANCE));
  }

  /**
   * Lists {@code Studio} resources visible to the authenticated caller with optional {@code mine}
   * filtering and AIP-158 cursor pagination.
   */
  @GetMapping(path = STUDIOS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> listStudios(
      @RequestParam(name = "mine", required = false) @Nullable Boolean mine,
      @RequestParam(name = "pageSize", required = false) @Nullable Integer pageSize,
      @RequestParam(name = "pageToken", required = false) @Nullable String pageToken,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routePageRequest(
        mine,
        pageSize,
        pageToken,
        pageRequest -> executeListStudios(pageRequest, principal),
        detail -> responseFactory.badRequest(detail, StudioValidationSupport.STUDIOS_INSTANCE));
  }

  /**
   * Retrieves a single {@code Studio} resource unambiguously by either its external RFC 9562 UUIDv4
   * {@code public_id} or its non-UUID {@code StudioAlias}.
   */
  @GetMapping(path = STUDIO_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> getStudio(
      @PathVariable("studio") String studio,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeTarget(
        studio,
        target -> executeGetStudio(studio, target, principal),
        detail -> responseFactory.badRequest(detail, StudioValidationSupport.STUDIOS_INSTANCE));
  }

  private ResponseEntity<?> executeCreateStudio(
      CreateStudioCommand command, TaytAuthenticatedPrincipal principal) {
    var result = studioService.createStudio(principal, command);
    return responseFactory.createStudioResponse(result, StudioValidationSupport.STUDIOS_INSTANCE);
  }

  private ResponseEntity<?> executeListStudios(
      StudioPageRequest pageRequest, TaytAuthenticatedPrincipal principal) {
    var result = studioService.listStudios(principal, pageRequest);
    return responseFactory.listStudiosResponse(result, StudioValidationSupport.STUDIOS_INSTANCE);
  }

  private ResponseEntity<?> executeGetStudio(
      String rawStudio, StudioResourceTarget target, TaytAuthenticatedPrincipal principal) {
    var result = studioService.fetchStudio(principal, target);
    return responseFactory.getStudioResponse(
        result, StudioValidationSupport.safeStudioInstance(rawStudio));
  }
}
