package org.larpconnect.tayt.server.profile;

import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.collect.ImmutableList;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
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
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.OptionalTextMutation;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.UserProfileRecord;

/**
 * Pure logic operations supporting {@link DefaultProfileService} and {@link
 * DefaultPronounPresetService} routing, authorization checks, command/response mapping, and
 * pagination slicing without I/O.
 */
final class ProfileFlowSupport {
  private static final String INVALID_PAGE_TOKEN_DETAIL = "Invalid pageToken";
  private static final String PRESET_NOT_FOUND_DETAIL = "Pronoun preset not found";

  private ProfileFlowSupport() {}

  /** Routes a nullable raw session cookie token to missing/blank or present continuations. */
  static <R> R routeSessionToken(
      @Nullable String rawSessionToken, Supplier<R> onMissing, Function<String, R> onPresent) {
    if (rawSessionToken == null || rawSessionToken.isBlank()) {
      return onMissing.get();
    }
    return onPresent.apply(rawSessionToken);
  }

  /** Routes an {@link Optional} to present or absent continuations. */
  static <V, R> R routeOptional(Optional<V> value, Function<V, R> onPresent, Supplier<R> onAbsent) {
    if (value.isPresent()) {
      return onPresent.apply(value.orElseThrow());
    }
    return onAbsent.get();
  }

  /**
   * Authorizes a {@link UserResourceTarget} against the authenticated caller's external UUIDv4
   * {@link PublicUserId}.
   */
  static <R> R routeTargetAuthorization(
      UserResourceTarget target,
      PublicUserId callerPublicId,
      Supplier<R> onAuthorized,
      Supplier<R> onForbidden) {
    return switch (target) {
      case UserResourceTarget.Me ignored -> onAuthorized.get();
      case UserResourceTarget.ByPublicId(var requestedPublicId) ->
          callerPublicId.equals(requestedPublicId) ? onAuthorized.get() : onForbidden.get();
    };
  }

  /** Converts a validated {@code :api} {@link ProfileMutation} into a {@code :database} command. */
  static ProfileUpdateCommand toProfileUpdateCommand(ProfileMutation mutation) {
    return new ProfileUpdateCommand(
        mutation.displayName(),
        toOptionalTextMutation(mutation.pronouns()),
        toOptionalTextMutation(mutation.background()));
  }

  /** Converts an {@link OptionalTextChange} into its {@code :database} three-state counterpart. */
  static OptionalTextMutation toOptionalTextMutation(OptionalTextChange change) {
    return switch (change) {
      case OptionalTextChange.Unchanged ignored -> new OptionalTextMutation.Unchanged();
      case OptionalTextChange.Set(var value) -> new OptionalTextMutation.Set(value);
      case OptionalTextChange.Clear ignored -> new OptionalTextMutation.Clear();
    };
  }

  /**
   * Maps a persisted {@link UserProfileRecord} into a canonical AIP-122 {@link ProfileResponse}.
   */
  static ProfileResponse toProfileResponse(UserProfileRecord record) {
    return new ProfileResponse(
        ProfileResponse.canonicalName(record.publicId()),
        record.displayName(),
        record.pronouns().orElse(null),
        record.background().orElse(null),
        record.updateTime());
  }

  /**
   * Maps an {@link OnboardingCompletionRecord} into an AIP-136 {@link CompleteOnboardingResponse}.
   */
  static CompleteOnboardingResponse toCompleteOnboardingResponse(
      OnboardingCompletionRecord completion) {
    return new CompleteOnboardingResponse(
        toProfileResponse(completion.profile()), completion.completeTime());
  }

  /** Maps a {@link PronounPresetRecord} into a canonical AIP-122 {@link PronounPresetResponse}. */
  static PronounPresetResponse toPronounPresetResponse(PronounPresetRecord record) {
    return new PronounPresetResponse(
        PronounPresetResponse.canonicalName(record.id()), record.label());
  }

  /**
   * Slices an ordered list of cached pronoun presets using AIP-158 offset pagination, rejecting
   * offsets strictly beyond the collection length as an invalid {@code pageToken}.
   */
  static ListPronounPresetsResult paginatePronounPresets(
      ImmutableList<PronounPresetRecord> presets, PronounPresetPageRequest pageRequest) {
    var total = presets.size();
    var offset = pageRequest.offset();
    if (offset > total) {
      return new ListPronounPresetsResult.BadRequest(INVALID_PAGE_TOKEN_DETAIL);
    }
    var endIndex = offset + Math.min(pageRequest.pageSize(), total - offset);
    var items =
        presets.subList(offset, endIndex).stream()
            .map(ProfileFlowSupport::toPronounPresetResponse)
            .collect(toImmutableList());
    var nextPageToken = endIndex < total ? PronounPresetPageRequest.encodePageToken(endIndex) : "";
    return new ListPronounPresetsResult.Success(
        new ListPronounPresetsResponse(items, nextPageToken));
  }

  /** Finds a single curated pronoun preset by its RFC 9562 UUIDv7 identifier. */
  static GetPronounPresetResult findPronounPreset(
      ImmutableList<PronounPresetRecord> presets, EntityId presetId) {
    return presets.stream()
        .filter(record -> record.id().equals(presetId))
        .findFirst()
        .<GetPronounPresetResult>map(
            record -> new GetPronounPresetResult.Found(toPronounPresetResponse(record)))
        .orElseGet(() -> new GetPronounPresetResult.NotFound(PRESET_NOT_FOUND_DETAIL));
  }
}
