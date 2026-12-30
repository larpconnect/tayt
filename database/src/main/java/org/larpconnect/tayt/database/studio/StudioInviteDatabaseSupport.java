package org.larpconnect.tayt.database.studio;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Pure validation, normalization, lifecycle state computation, non-PII inspection evaluation, and
 * continuation-routing helpers for Studio magic-link invite persistence.
 */
final class StudioInviteDatabaseSupport {
  static final int SHA_256_BYTE_LENGTH = 32;
  static final int MAX_LABEL_LENGTH = 255;

  private StudioInviteDatabaseSupport() {}

  record InviteInspectionRow(
      Instant expireTime,
      boolean redeemed,
      boolean revoked,
      boolean emailRestricted,
      boolean verifiedEmailMatches) {}

  static String requireSha256Base64Url(String fieldName, String encoded) {
    checkArgument(
        !ControlCharacters.containsControlChar(encoded),
        "%s must not contain control characters",
        fieldName);
    checkArgument(!encoded.isBlank(), "%s must not be blank", fieldName);
    var decoded = TokenDigests.decodeBase64Url(encoded);
    checkArgument(
        decoded.length == SHA_256_BYTE_LENGTH,
        "%s must decode to exactly %s bytes",
        fieldName,
        SHA_256_BYTE_LENGTH);
    var canonical = TokenDigests.encodeBase64Url(decoded);
    checkArgument(canonical.equals(encoded), "%s must be canonical unpadded Base64URL", fieldName);
    return canonical;
  }

  static Optional<String> normalizeOptionalSha256Base64Url(
      String fieldName, Optional<String> encoded) {
    return encoded.map(raw -> requireSha256Base64Url(fieldName, raw));
  }

  static Optional<String> normalizeOptionalLabel(Optional<String> label) {
    return label.flatMap(StudioInviteDatabaseSupport::normalizeLabel);
  }

  static void requireExpireTimeAfterCreateTime(Instant createTime, Instant expireTime) {
    checkArgument(expireTime.isAfter(createTime), "expireTime must be strictly after createTime");
  }

  static Instant clampNotBefore(Instant floor, Instant candidate) {
    return candidate.isBefore(floor) ? floor : candidate;
  }

  static void requireConsistentLifecycleFields(
      StudioInviteState state,
      Instant createTime,
      Optional<Instant> redeemTime,
      Optional<Instant> revokeTime,
      Optional<PublicStudioId> redeemedStudioPublicId,
      Optional<StudioAlias> redeemedStudioAlias) {
    if (state == StudioInviteState.REDEEMED) {
      requireRedeemedFields(
          createTime, redeemTime, revokeTime, redeemedStudioPublicId, redeemedStudioAlias);
    } else if (state == StudioInviteState.REVOKED) {
      requireRevokedFields(
          createTime, redeemTime, revokeTime, redeemedStudioPublicId, redeemedStudioAlias);
    } else {
      requireOpenLifecycleFields(
          redeemTime, revokeTime, redeemedStudioPublicId, redeemedStudioAlias);
    }
  }

  static StudioInviteState computeState(
      boolean redeemed, boolean revoked, Instant expireTime, Instant now) {
    if (redeemed) {
      return StudioInviteState.REDEEMED;
    }
    if (revoked) {
      return StudioInviteState.REVOKED;
    }
    if (!now.isBefore(expireTime)) {
      return StudioInviteState.EXPIRED;
    }
    return StudioInviteState.ACTIVE;
  }

  static InspectStudioInviteOutcome evaluateInspection(
      Optional<InviteInspectionRow> row, Instant now) {
    if (row.isEmpty()) {
      return new InspectStudioInviteOutcome.InvalidToken();
    }
    var inspection = row.orElseThrow();
    if (inspection.redeemed()) {
      return new InspectStudioInviteOutcome.AlreadyRedeemed();
    }
    if (inspection.revoked()) {
      return new InspectStudioInviteOutcome.Revoked();
    }
    if (!now.isBefore(inspection.expireTime())) {
      return new InspectStudioInviteOutcome.Expired();
    }
    if (inspection.emailRestricted() && !inspection.verifiedEmailMatches()) {
      return new InspectStudioInviteOutcome.EmailMismatch();
    }
    return new InspectStudioInviteOutcome.Usable(inspection.expireTime());
  }

  static CreateStudioInviteOutcome.Created createdInviteOutcome(CreateStudioInviteCommand command) {
    var record =
        new StudioInviteRecord(
            command.inviteId(),
            StudioInviteState.ACTIVE,
            command.createTime(),
            command.expireTime(),
            command.restrictedEmail(),
            command.label(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    return new CreateStudioInviteOutcome.Created(record);
  }

  static RevokeStudioInviteOutcome requireRevokedInvite(
      StudioInviteId inviteId, Optional<StudioInviteRecord> found) {
    checkState(found.isPresent(), "Locked Studio invite disappeared before reload: %s", inviteId);
    return new RevokeStudioInviteOutcome.Revoked(found.orElseThrow());
  }

  static <T> T routeAdminAuthorized(
      boolean isAdmin, Supplier<T> onForbidden, Supplier<T> onAuthorized) {
    if (!isAdmin) {
      return onForbidden.get();
    }
    return onAuthorized.get();
  }

  static StudioInvitePageResult routePageToken(
      Optional<String> rawPageToken,
      Function<Optional<StudioInvitePageCursor>, StudioInvitePageResult> onValidCursor) {
    if (rawPageToken.isEmpty() || rawPageToken.orElseThrow().isEmpty()) {
      return onValidCursor.apply(Optional.empty());
    }
    var decoded = StudioInvitePageCursor.decode(rawPageToken.orElseThrow());
    if (decoded.isEmpty()) {
      return new StudioInvitePageResult.InvalidPageToken();
    }
    return onValidCursor.apply(decoded);
  }

  static RevokeStudioInviteOutcome routeInviteLocked(
      Optional<Instant> lockedCreateTime, Function<Instant, RevokeStudioInviteOutcome> onLocked) {
    if (lockedCreateTime.isEmpty()) {
      return new RevokeStudioInviteOutcome.NotFound();
    }
    return onLocked.apply(lockedCreateTime.orElseThrow());
  }

  static RevokeStudioInviteOutcome routeNotRedeemed(
      boolean redeemed, Supplier<RevokeStudioInviteOutcome> onUnredeemed) {
    if (redeemed) {
      return new RevokeStudioInviteOutcome.AlreadyRedeemed();
    }
    return onUnredeemed.get();
  }

  private static Optional<String> normalizeLabel(String raw) {
    checkArgument(
        !ControlCharacters.containsControlChar(raw), "label must not contain control characters");
    var stripped = raw.strip();
    if (stripped.isEmpty()) {
      return Optional.empty();
    }
    checkArgument(
        stripped.length() <= MAX_LABEL_LENGTH,
        "label must be at most %s characters",
        MAX_LABEL_LENGTH);
    return Optional.of(stripped);
  }

  private static void requireRedeemedFields(
      Instant createTime,
      Optional<Instant> redeemTime,
      Optional<Instant> revokeTime,
      Optional<PublicStudioId> redeemedStudioPublicId,
      Optional<StudioAlias> redeemedStudioAlias) {
    checkArgument(redeemTime.isPresent(), "redeemTime must be present when state is REDEEMED");
    checkArgument(
        !redeemTime.orElseThrow().isBefore(createTime), "redeemTime must not precede createTime");
    checkArgument(
        redeemedStudioPublicId.isPresent(),
        "redeemedStudioPublicId must be present when state is REDEEMED");
    checkArgument(
        redeemedStudioAlias.isPresent(),
        "redeemedStudioAlias must be present when state is REDEEMED");
    checkArgument(revokeTime.isEmpty(), "revokeTime must be empty when state is REDEEMED");
  }

  private static void requireRevokedFields(
      Instant createTime,
      Optional<Instant> redeemTime,
      Optional<Instant> revokeTime,
      Optional<PublicStudioId> redeemedStudioPublicId,
      Optional<StudioAlias> redeemedStudioAlias) {
    checkArgument(revokeTime.isPresent(), "revokeTime must be present when state is REVOKED");
    checkArgument(
        !revokeTime.orElseThrow().isBefore(createTime), "revokeTime must not precede createTime");
    checkArgument(redeemTime.isEmpty(), "redeemTime must be empty when state is REVOKED");
    checkArgument(
        redeemedStudioPublicId.isEmpty(),
        "redeemedStudioPublicId must be empty when state is REVOKED");
    checkArgument(
        redeemedStudioAlias.isEmpty(), "redeemedStudioAlias must be empty when state is REVOKED");
  }

  private static void requireOpenLifecycleFields(
      Optional<Instant> redeemTime,
      Optional<Instant> revokeTime,
      Optional<PublicStudioId> redeemedStudioPublicId,
      Optional<StudioAlias> redeemedStudioAlias) {
    checkArgument(redeemTime.isEmpty(), "redeemTime must be empty when state is ACTIVE or EXPIRED");
    checkArgument(revokeTime.isEmpty(), "revokeTime must be empty when state is ACTIVE or EXPIRED");
    checkArgument(
        redeemedStudioPublicId.isEmpty(),
        "redeemedStudioPublicId must be empty when state is ACTIVE or EXPIRED");
    checkArgument(
        redeemedStudioAlias.isEmpty(),
        "redeemedStudioAlias must be empty when state is ACTIVE or EXPIRED");
  }
}
