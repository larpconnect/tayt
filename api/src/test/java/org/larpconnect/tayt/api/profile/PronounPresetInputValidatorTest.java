package org.larpconnect.tayt.api.profile;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.EntityId;

final class PronounPresetInputValidatorTest {
  private static final String VALID_UUID_V7 = "01a2afa5-ac00-7000-8000-000000000001";
  private static final String VALID_UUID_V4 = "f47ac10b-58cc-4372-a567-0e02b2c3d479";

  private final PronounPresetInputValidator validator = PronounPresetInputValidator.create();

  @Test
  void routePageRequest_defaultsCoercionAndTokens_behavesPerAip132AndAip158() {
    var defaultPage =
        validator.routePageRequest(
            null, null, Optional::of, err -> Optional.<PronounPresetPageRequest>empty());
    var zeroPage =
        validator.routePageRequest(
            0, "", Optional::of, err -> Optional.<PronounPresetPageRequest>empty());
    var customPage =
        validator.routePageRequest(
            3,
            PronounPresetPageRequest.encodePageToken(6),
            Optional::of,
            err -> Optional.<PronounPresetPageRequest>empty());
    var cappedPage =
        validator.routePageRequest(
            500, null, Optional::of, err -> Optional.<PronounPresetPageRequest>empty());

    assertThat(defaultPage)
        .contains(new PronounPresetPageRequest(PronounPresetPageRequest.DEFAULT_PAGE_SIZE, 0));
    assertThat(zeroPage)
        .contains(new PronounPresetPageRequest(PronounPresetPageRequest.DEFAULT_PAGE_SIZE, 0));
    assertThat(customPage).contains(new PronounPresetPageRequest(3, 6));
    assertThat(cappedPage)
        .contains(new PronounPresetPageRequest(PronounPresetPageRequest.MAX_PAGE_SIZE, 0));

    assertThat(validator.routePageRequest(-1, null, Object::toString, err -> "err:" + err))
        .startsWith("err:");
    assertThat(
            validator.routePageRequest(
                3, "not-a-valid-token", Object::toString, err -> "err:" + err))
        .startsWith("err:");
  }

  @Test
  void routePresetId_uuidV7AndInvalidIds_dispatchesCorrectly() {
    var validId =
        validator.routePresetId(VALID_UUID_V7, Optional::of, err -> Optional.<EntityId>empty());

    assertThat(validId).contains(EntityId.parse(VALID_UUID_V7));
    assertThat(validator.routePresetId(VALID_UUID_V4, Object::toString, err -> "err:" + err))
        .startsWith("err:");
    assertThat(
            validator.routePresetId(
                VALID_UUID_V7.toUpperCase(Locale.ROOT), Object::toString, err -> "err:" + err))
        .startsWith("err:");
    assertThat(validator.routePresetId("bad-id", Object::toString, err -> "err:" + err))
        .startsWith("err:");
  }
}
