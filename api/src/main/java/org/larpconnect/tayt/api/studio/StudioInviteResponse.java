package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import tools.jackson.databind.annotation.JsonSerialize;

/**
 * Immutable JSON audit projection of a single-use Studio magic-link invite visible exclusively to
 * Instance Admins, matching the closed {@code StudioInvite} schema in {@code openapi.json}.
 *
 * @param name canonical AIP-122 resource name ({@code studioInvites/<uuidv7>})
 * @param state computed lifecycle state ({@code ACTIVE}, {@code REDEEMED}, {@code REVOKED}, or
 *     {@code EXPIRED})
 * @param restrictedEmail optional lowercase normalized verified email required to redeem this
 *     invite; omitted from JSON when {@code null}
 * @param label optional trimmed single-line admin-only audit label (1..255 chars); omitted from
 *     JSON when {@code null}
 * @param createTime RFC 3339 UTC timestamp when the invite was minted (AIP-142)
 * @param expireTime RFC 3339 UTC timestamp when the invite expires (AIP-142)
 * @param redeemTime optional RFC 3339 UTC timestamp when the invite was redeemed (present only when
 *     {@code state == REDEEMED})
 * @param revokeTime optional RFC 3339 UTC timestamp when the invite was revoked (present only when
 *     {@code state == REVOKED})
 * @param redeemedStudio optional canonical AIP-122 Studio name ({@code studios/<uuidv4>}) created
 *     via this invite (present only when {@code state == REDEEMED})
 * @param redeemedStudioAlias optional {@link StudioAlias} of the redeemed Studio (present only when
 *     {@code state == REDEEMED})
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
  "name",
  "state",
  "restrictedEmail",
  "label",
  "createTime",
  "expireTime",
  "redeemTime",
  "revokeTime",
  "redeemedStudio",
  "redeemedStudioAlias"
})
public record StudioInviteResponse(
    String name,
    StudioInviteState state,
    @Nullable String restrictedEmail,
    @Nullable String label,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant expireTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) @Nullable Instant redeemTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) @Nullable Instant revokeTime,
    @Nullable String redeemedStudio,
    @JsonSerialize(using = StudioAliasSerializer.class) @Nullable StudioAlias redeemedStudioAlias) {

  /** Validates canonical resource names, optional metadata bounds, timestamps, and state fields. */
  public StudioInviteResponse {
    checkArgument(
        StudioValidationSupport.isCanonicalStudioInviteName(name),
        "Studio invite name must match canonical studioInvites/<uuidv7>: %s",
        name);
    if (restrictedEmail != null) {
      StudioValidationSupport.requireNormalizedEmail(restrictedEmail);
    }
    if (label != null) {
      StudioValidationSupport.requireInviteLabel(label);
    }
    validateTimestamps(createTime, expireTime, redeemTime, revokeTime);
    if (redeemedStudio != null) {
      checkArgument(
          StudioValidationSupport.isCanonicalStudioName(redeemedStudio),
          "redeemedStudio must match canonical studios/<uuidv4>: %s",
          redeemedStudio);
    }
    validateLifecycleFields(state, redeemTime, revokeTime, redeemedStudio, redeemedStudioAlias);
  }

  /** Builds the canonical AIP-122 Studio invite resource name for {@code studioInviteId}. */
  public static String canonicalName(StudioInviteId studioInviteId) {
    return "studioInvites/" + studioInviteId.value();
  }

  /**
   * Returns the canonical relative HTTP {@code Location} URI ({@code
   * /api/v1/studioInvites/<uuidv7>}).
   */
  public URI locationUri() {
    return URI.create("/api/v1/" + name);
  }

  @Override
  public String toString() {
    return "StudioInviteResponse[name="
        + name
        + ", state="
        + state
        + ", restrictedEmail="
        + (restrictedEmail == null ? "null" : "[REDACTED]")
        + ", label="
        + (label == null ? "null" : "[REDACTED]")
        + ", createTime="
        + createTime
        + ", expireTime="
        + expireTime
        + ", redeemTime="
        + redeemTime
        + ", revokeTime="
        + revokeTime
        + ", redeemedStudio="
        + redeemedStudio
        + ", redeemedStudioAlias="
        + redeemedStudioAlias
        + "]";
  }

  private static void validateTimestamps(
      Instant createTime,
      Instant expireTime,
      @Nullable Instant redeemTime,
      @Nullable Instant revokeTime) {
    checkArgument(expireTime.isAfter(createTime), "expireTime must be after createTime");
    if (redeemTime != null) {
      checkArgument(!redeemTime.isBefore(createTime), "redeemTime must not precede createTime");
    }
    if (revokeTime != null) {
      checkArgument(!revokeTime.isBefore(createTime), "revokeTime must not precede createTime");
    }
  }

  private static void validateLifecycleFields(
      StudioInviteState state,
      @Nullable Instant redeemTime,
      @Nullable Instant revokeTime,
      @Nullable String redeemedStudio,
      @Nullable StudioAlias redeemedStudioAlias) {
    if (state == StudioInviteState.REDEEMED) {
      checkArgument(
          hasAllRedemptionFields(redeemTime, redeemedStudio, redeemedStudioAlias)
              && revokeTime == null,
          "REDEEMED invites must populate redeemTime, redeemedStudio, and redeemedStudioAlias"
              + " without revokeTime");
      return;
    }
    if (state == StudioInviteState.REVOKED) {
      checkArgument(
          revokeTime != null
              && hasNoRedemptionFields(redeemTime, redeemedStudio, redeemedStudioAlias),
          "REVOKED invites must populate revokeTime without redemption fields");
      return;
    }
    checkArgument(
        revokeTime == null
            && hasNoRedemptionFields(redeemTime, redeemedStudio, redeemedStudioAlias),
        "ACTIVE and EXPIRED invites must not populate redemption or revocation fields");
  }

  private static boolean hasAllRedemptionFields(
      @Nullable Instant redeemTime,
      @Nullable String redeemedStudio,
      @Nullable StudioAlias redeemedStudioAlias) {
    return redeemTime != null && redeemedStudio != null && redeemedStudioAlias != null;
  }

  private static boolean hasNoRedemptionFields(
      @Nullable Instant redeemTime,
      @Nullable String redeemedStudio,
      @Nullable StudioAlias redeemedStudioAlias) {
    return redeemTime == null && redeemedStudio == null && redeemedStudioAlias == null;
  }
}
