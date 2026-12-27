package org.larpconnect.tayt.api.profile;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.common.id.EntityId;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Spring MVC controller exposing Google AIP-aligned {@code /api/v1/pronounPresets}
 * collection {@code List} and {@code Get} endpoints.
 */
@RestController
public final class PronounPresetController {
  /** Canonical path for listing curated pronoun presets with AIP-158 pagination. */
  public static final String PRONOUN_PRESETS_PATH = "/api/v1/pronounPresets";

  /** Canonical path template for retrieving a single curated pronoun preset by UUIDv7. */
  public static final String PRONOUN_PRESET_PATH = "/api/v1/pronounPresets/{pronounPreset}";

  private final PronounPresetService presetService;
  private final SessionCookieSupport cookieSupport;
  private final PronounPresetInputValidator inputValidator;
  private final ProfileHttpResponseFactory responseFactory;

  private PronounPresetController(
      PronounPresetService presetService,
      SessionCookieSupport cookieSupport,
      PronounPresetInputValidator inputValidator,
      ProfileHttpResponseFactory responseFactory) {
    this.presetService = presetService;
    this.cookieSupport = cookieSupport;
    this.inputValidator = inputValidator;
    this.responseFactory = responseFactory;
  }

  /** Creates a new {@link PronounPresetController} wired with the given service and settings. */
  public static PronounPresetController create(
      PronounPresetService presetService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var inputValidator = PronounPresetInputValidator.create();
    var responseFactory = ProfileHttpResponseFactory.create(cookieSupport);
    return create(presetService, cookieSupport, inputValidator, responseFactory);
  }

  static PronounPresetController create(
      PronounPresetService presetService,
      SessionCookieSupport cookieSupport,
      PronounPresetInputValidator inputValidator,
      ProfileHttpResponseFactory responseFactory) {
    return new PronounPresetController(
        presetService, cookieSupport, inputValidator, responseFactory);
  }

  /**
   * Lists curated pronoun presets in deterministic sort order with optional AIP-158 {@code
   * pageSize} and {@code pageToken} pagination parameters.
   */
  @GetMapping(path = PRONOUN_PRESETS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> listPronounPresets(
      @RequestParam(name = "pageSize", required = false) @Nullable Integer pageSize,
      @RequestParam(name = "pageToken", required = false) @Nullable String pageToken,
      @RequestHeader HttpHeaders headers) {
    return inputValidator.routePageRequest(
        pageSize,
        pageToken,
        pageRequest -> executeListPresets(pageRequest, headers),
        detail ->
            responseFactory.badRequest(detail, ProfileValidationSupport.PRONOUN_PRESETS_INSTANCE));
  }

  /** Retrieves a single curated pronoun preset by its RFC 9562 UUIDv7 identifier. */
  @GetMapping(path = PRONOUN_PRESET_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> getPronounPreset(
      @PathVariable("pronounPreset") String pronounPreset, @RequestHeader HttpHeaders headers) {
    return inputValidator.routePresetId(
        pronounPreset,
        presetId -> executeGetPreset(pronounPreset, presetId, headers),
        detail ->
            responseFactory.badRequest(detail, ProfileValidationSupport.PRONOUN_PRESETS_INSTANCE));
  }

  private ResponseEntity<?> executeListPresets(
      PronounPresetPageRequest pageRequest, HttpHeaders headers) {
    var rawSessionToken = cookieSupport.extractSessionToken(headers);
    var result = presetService.listPronounPresets(rawSessionToken, pageRequest);
    return responseFactory.listPronounPresetsResponse(
        result, ProfileValidationSupport.PRONOUN_PRESETS_INSTANCE);
  }

  private ResponseEntity<?> executeGetPreset(
      String rawPresetId, EntityId presetId, HttpHeaders headers) {
    var rawSessionToken = cookieSupport.extractSessionToken(headers);
    var result = presetService.fetchPronounPreset(rawSessionToken, presetId);
    return responseFactory.getPronounPresetResponse(
        result, ProfileValidationSupport.safePronounPresetInstance(rawPresetId));
  }
}
