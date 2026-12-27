package org.larpconnect.tayt.server.profile;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResponse;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResponse;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.OptionalTextChange;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResponse;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetResponse;
import org.larpconnect.tayt.api.profile.UserResourceTarget;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.OptionalTextMutation;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.UserProfileRecord;

final class ProfileFlowSupportTest {
  private static final Instant UPDATE_TIME = Instant.parse("2026-12-26T12:00:00Z");
  private static final Instant COMPLETE_TIME = Instant.parse("2026-12-26T11:30:00Z");

  private final UuidGenerator uuidGenerator = UuidGenerator.system();

  @Test
  void routeSessionToken_nullBlankAndPresent_routesToExpectedContinuation() {
    assertThat(ProfileFlowSupport.routeSessionToken(null, () -> "missing", token -> "ok:" + token))
        .isEqualTo("missing");
    assertThat(ProfileFlowSupport.routeSessionToken("", () -> "missing", token -> "ok:" + token))
        .isEqualTo("missing");
    assertThat(ProfileFlowSupport.routeSessionToken("   ", () -> "missing", token -> "ok:" + token))
        .isEqualTo("missing");
    assertThat(
            ProfileFlowSupport.routeSessionToken("tok-1", () -> "missing", token -> "ok:" + token))
        .isEqualTo("ok:tok-1");
  }

  @Test
  void routeOptional_presentAndAbsent_routesToExpectedContinuation() {
    assertThat(ProfileFlowSupport.routeOptional(Optional.of("v"), v -> "hit:" + v, () -> "miss"))
        .isEqualTo("hit:v");
    assertThat(ProfileFlowSupport.routeOptional(Optional.empty(), v -> "hit:" + v, () -> "miss"))
        .isEqualTo("miss");
  }

  @Test
  void routeTargetAuthorization_meOwnPublicIdAndOtherPublicId_enforcesSelfOnlyAccess() {
    var callerPublicId = uuidGenerator.nextPublicUserId();
    var otherPublicId = uuidGenerator.nextPublicUserId();

    assertThat(
            ProfileFlowSupport.routeTargetAuthorization(
                new UserResourceTarget.Me(), callerPublicId, () -> "allow", () -> "deny"))
        .isEqualTo("allow");
    assertThat(
            ProfileFlowSupport.routeTargetAuthorization(
                new UserResourceTarget.ByPublicId(callerPublicId),
                callerPublicId,
                () -> "allow",
                () -> "deny"))
        .isEqualTo("allow");
    assertThat(
            ProfileFlowSupport.routeTargetAuthorization(
                new UserResourceTarget.ByPublicId(otherPublicId),
                callerPublicId,
                () -> "allow",
                () -> "deny"))
        .isEqualTo("deny");
  }

  @Test
  void toProfileUpdateCommand_allOptionalChangeVariants_mapsCleanlyToDatabaseCommand() {
    var setAndClear =
        new ProfileMutation(
            Optional.of("Rowan Vale"),
            new OptionalTextChange.Set("she/they"),
            new OptionalTextChange.Clear());
    var unchanged =
        new ProfileMutation(
            Optional.empty(),
            new OptionalTextChange.Unchanged(),
            new OptionalTextChange.Set("Nordic larp.\nHappy to NPC."));

    assertThat(ProfileFlowSupport.toProfileUpdateCommand(setAndClear))
        .isEqualTo(
            new ProfileUpdateCommand(
                Optional.of("Rowan Vale"),
                new OptionalTextMutation.Set("she/they"),
                new OptionalTextMutation.Clear()));
    assertThat(ProfileFlowSupport.toProfileUpdateCommand(unchanged))
        .isEqualTo(
            new ProfileUpdateCommand(
                Optional.empty(),
                new OptionalTextMutation.Unchanged(),
                new OptionalTextMutation.Set("Nordic larp.\nHappy to NPC.")));
  }

  @Test
  void toProfileResponseAndCompleteOnboardingResponse_withAndWithoutOptionals_emitCanonicalNames() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    var fullProfile =
        new UserProfileRecord(
            userId,
            publicId,
            "Alice Vane",
            Optional.of("they/them"),
            Optional.of("Parlor larp.\nStoryteller."),
            UPDATE_TIME);
    var minimalProfile =
        new UserProfileRecord(
            userId, publicId, "Alice Vane", Optional.empty(), Optional.empty(), UPDATE_TIME);

    assertThat(ProfileFlowSupport.toProfileResponse(fullProfile))
        .isEqualTo(
            new ProfileResponse(
                "users/" + publicId.value() + "/profile",
                "Alice Vane",
                "they/them",
                "Parlor larp.\nStoryteller.",
                UPDATE_TIME));
    assertThat(ProfileFlowSupport.toProfileResponse(minimalProfile))
        .isEqualTo(
            new ProfileResponse(
                "users/" + publicId.value() + "/profile", "Alice Vane", null, null, UPDATE_TIME));
    assertThat(
            ProfileFlowSupport.toCompleteOnboardingResponse(
                new OnboardingCompletionRecord(fullProfile, COMPLETE_TIME)))
        .isEqualTo(
            new CompleteOnboardingResponse(
                ProfileFlowSupport.toProfileResponse(fullProfile), COMPLETE_TIME));
  }

  @Test
  void paginatePronounPresets_fullListAndMultiPageSlicing_emitsCanonicalNamesAndTokens() {
    var presets = samplePresets();

    var all =
        (ListPronounPresetsResult.Success)
            ProfileFlowSupport.paginatePronounPresets(
                presets,
                new PronounPresetPageRequest(PronounPresetPageRequest.DEFAULT_PAGE_SIZE, 0));
    assertThat(all.response().pronounPresets()).hasSize(8);
    assertThat(all.response().nextPageToken()).isEmpty();
    assertThat(all.response().pronounPresets().getFirst())
        .isEqualTo(
            new PronounPresetResponse(
                PronounPresetResponse.canonicalName(presets.getFirst().id()), "he/him"));

    var page1 =
        (ListPronounPresetsResult.Success)
            ProfileFlowSupport.paginatePronounPresets(presets, new PronounPresetPageRequest(3, 0));
    assertThat(page1.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("he/him", "she/her", "they/them");
    assertThat(page1.response().nextPageToken())
        .isEqualTo(PronounPresetPageRequest.encodePageToken(3));

    var page2 =
        (ListPronounPresetsResult.Success)
            ProfileFlowSupport.paginatePronounPresets(presets, new PronounPresetPageRequest(3, 3));
    assertThat(page2.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("she/they", "he/they", "xe/xem/xyr");
    assertThat(page2.response().nextPageToken())
        .isEqualTo(PronounPresetPageRequest.encodePageToken(6));

    var page3 =
        (ListPronounPresetsResult.Success)
            ProfileFlowSupport.paginatePronounPresets(presets, new PronounPresetPageRequest(3, 6));
    assertThat(page3.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("ask", "any");
    assertThat(page3.response().nextPageToken()).isEmpty();
  }

  @Test
  void paginatePronounPresets_emptyExactEndAndOutOfRangeOffset_handlesBoundaries() {
    var presets = samplePresets();

    assertThat(
            ProfileFlowSupport.paginatePronounPresets(presets, new PronounPresetPageRequest(3, 8)))
        .isEqualTo(
            new ListPronounPresetsResult.Success(
                new ListPronounPresetsResponse(ImmutableList.of(), "")));
    assertThat(
            ProfileFlowSupport.paginatePronounPresets(
                ImmutableList.of(), new PronounPresetPageRequest(10, 0)))
        .isEqualTo(
            new ListPronounPresetsResult.Success(
                new ListPronounPresetsResponse(ImmutableList.of(), "")));
    assertThat(
            ProfileFlowSupport.paginatePronounPresets(presets, new PronounPresetPageRequest(3, 9)))
        .isEqualTo(new ListPronounPresetsResult.BadRequest("Invalid pageToken"));
  }

  @Test
  void findPronounPreset_existingAndUnknownUuidV7_returnsFoundOrNotFound() {
    var presets = samplePresets();
    var target = presets.get(2);
    var missingId = uuidGenerator.nextEntityId();

    assertThat(ProfileFlowSupport.findPronounPreset(presets, target.id()))
        .isEqualTo(
            new GetPronounPresetResult.Found(
                new PronounPresetResponse(
                    PronounPresetResponse.canonicalName(target.id()), target.label())));
    assertThat(ProfileFlowSupport.findPronounPreset(presets, missingId))
        .isEqualTo(new GetPronounPresetResult.NotFound("Pronoun preset not found"));
  }

  private ImmutableList<PronounPresetRecord> samplePresets() {
    var labels =
        ImmutableList.of(
            "he/him", "she/her", "they/them", "she/they", "he/they", "xe/xem/xyr", "ask", "any");
    var builder = ImmutableList.<PronounPresetRecord>builder();
    for (int i = 0; i < labels.size(); i++) {
      EntityId id = uuidGenerator.nextEntityId();
      builder.add(new PronounPresetRecord(id, labels.get(i), i + 1));
    }
    return builder.build();
  }
}
