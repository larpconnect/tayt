package org.larpconnect.tayt.api.profile;

import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Pure Logic Operation validating AIP-158 {@code pageSize}/{@code pageToken} pagination parameters
 * and RFC 9562 UUIDv7 {@code pronounPreset} path parameters for {@link PronounPresetController}.
 */
final class PronounPresetInputValidator {
  private static final String NEGATIVE_PAGE_SIZE_DETAIL = "pageSize must not be negative.";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "pageToken is malformed or unsupported.";
  private static final String INVALID_PRESET_ID_DETAIL =
      "pronounPreset path parameter must be a valid RFC 9562 UUIDv7.";

  private PronounPresetInputValidator() {}

  static PronounPresetInputValidator create() {
    return new PronounPresetInputValidator();
  }

  <T> T routePageRequest(
      @Nullable Integer rawPageSize,
      @Nullable String rawPageToken,
      Function<PronounPresetPageRequest, T> onValid,
      Function<String, T> onInvalid) {
    if (rawPageSize != null && rawPageSize < 0) {
      return onInvalid.apply(NEGATIVE_PAGE_SIZE_DETAIL);
    }
    var effectivePageSize = resolveEffectivePageSize(rawPageSize);
    if (rawPageToken == null || rawPageToken.isEmpty()) {
      return onValid.apply(new PronounPresetPageRequest(effectivePageSize, 0));
    }
    var decodedOffset = PronounPresetPageRequest.decodePageToken(rawPageToken);
    if (decodedOffset.isEmpty()) {
      return onInvalid.apply(INVALID_PAGE_TOKEN_DETAIL);
    }
    return onValid.apply(new PronounPresetPageRequest(effectivePageSize, decodedOffset.getAsInt()));
  }

  <T> T routePresetId(
      String rawPresetId, Function<EntityId, T> onValid, Function<String, T> onInvalid) {
    if (!ProfileValidationSupport.isCanonicalUuidV7(rawPresetId)) {
      return onInvalid.apply(INVALID_PRESET_ID_DETAIL);
    }
    return onValid.apply(EntityId.parse(rawPresetId));
  }

  private static int resolveEffectivePageSize(@Nullable Integer rawPageSize) {
    if (rawPageSize == null || rawPageSize == 0) {
      return PronounPresetPageRequest.DEFAULT_PAGE_SIZE;
    }
    return Math.min(rawPageSize, PronounPresetPageRequest.MAX_PAGE_SIZE);
  }
}
