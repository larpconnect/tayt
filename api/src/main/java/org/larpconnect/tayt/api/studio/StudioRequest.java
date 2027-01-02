package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import tools.jackson.databind.annotation.JsonSerialize;

/**
 * Immutable JSON representation of a Studio approval request resource (AIP-121, AIP-122), matching
 * the closed {@code StudioRequest} schema in {@code openapi.json}.
 *
 * <p>Requester-scoped projections omit all Instance Admin moderation attribution ({@code
 * requester}, {@code requesterDisplayName}, {@code requesterEmail}, {@code decidedBy}, {@code
 * decidedByEmail}) and {@code privateRejectionReason}.
 *
 * @param name canonical AIP-122 resource name ({@code studioRequests/<uuidv7>})
 * @param state lifecycle state ({@code PENDING}, {@code APPROVED}, {@code REJECTED}, or {@code
 *     CANCELLED})
 * @param displayName trimmed single-line proposed Studio display name (1..120 chars)
 * @param alias proposed non-UUID lowercase kebab-case {@link StudioAlias}
 * @param description optional LF-normalized trimmed proposed Studio description (1..2000 chars)
 * @param requestNote optional LF-normalized trimmed note to Instance Admins (1..1000 chars)
 * @param createTime RFC 3339 UTC timestamp when the request was submitted (AIP-142)
 * @param approveTime optional RFC 3339 UTC timestamp when approved ({@code state == APPROVED})
 * @param rejectTime optional RFC 3339 UTC timestamp when rejected ({@code state == REJECTED})
 * @param cancelTime optional RFC 3339 UTC timestamp when cancelled ({@code state == CANCELLED})
 * @param sharedRejectionReason optional LF-normalized requester-visible rejection feedback (1..500
 *     chars; only when {@code state == REJECTED})
 * @param approvedStudio optional canonical AIP-122 Studio name ({@code studios/<uuidv4>}; present
 *     when {@code state == APPROVED})
 * @param approvedStudioAlias optional materialized {@link StudioAlias} (present when {@code state
 *     == APPROVED})
 * @param requester admin-only canonical AIP-122 User name ({@code users/<uuidv4>}) of the requester
 * @param requesterDisplayName admin-only single-line Profile display name of the requester (1..200
 *     chars)
 * @param requesterEmail admin-only normalized primary email of the requester (at most 254 chars)
 * @param privateRejectionReason admin-only optional LF-normalized private moderation note (1..1000
 *     chars; redacted in {@link #toString()})
 * @param decidedBy admin-only optional canonical AIP-122 User name ({@code users/<uuidv4>}) of the
 *     deciding Instance Admin
 * @param decidedByEmail admin-only optional normalized primary email of the deciding Instance Admin
 *     (at most 254 chars)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
  "name",
  "state",
  "displayName",
  "alias",
  "description",
  "requestNote",
  "createTime",
  "approveTime",
  "rejectTime",
  "cancelTime",
  "sharedRejectionReason",
  "approvedStudio",
  "approvedStudioAlias",
  "requester",
  "requesterDisplayName",
  "requesterEmail",
  "privateRejectionReason",
  "decidedBy",
  "decidedByEmail"
})
public record StudioRequest(
    String name,
    StudioRequestState state,
    String displayName,
    @JsonSerialize(using = StudioAliasSerializer.class) StudioAlias alias,
    @Nullable String description,
    @Nullable String requestNote,
    @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) @Nullable Instant approveTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) @Nullable Instant rejectTime,
    @JsonFormat(shape = JsonFormat.Shape.STRING) @Nullable Instant cancelTime,
    @Nullable String sharedRejectionReason,
    @Nullable String approvedStudio,
    @JsonSerialize(using = StudioAliasSerializer.class) @Nullable StudioAlias approvedStudioAlias,
    @Nullable String requester,
    @Nullable String requesterDisplayName,
    @Nullable String requesterEmail,
    @Nullable String privateRejectionReason,
    @Nullable String decidedBy,
    @Nullable String decidedByEmail) {

  /** Validates canonical resource names, text bounds, lifecycle consistency, and admin fields. */
  public StudioRequest {
    validateCoreFields(name, displayName, description, requestNote);
    validateLifecycleState(
        state,
        createTime,
        approveTime,
        rejectTime,
        cancelTime,
        sharedRejectionReason,
        privateRejectionReason,
        approvedStudio,
        approvedStudioAlias);
    validateAdminProjection(
        state,
        requester,
        requesterDisplayName,
        requesterEmail,
        privateRejectionReason,
        decidedBy,
        decidedByEmail);
  }

  /** Builds the canonical AIP-122 Studio request resource name for {@code studioRequestId}. */
  public static String canonicalName(StudioRequestId studioRequestId) {
    return "studioRequests/" + studioRequestId.value();
  }

  /** Builds the canonical AIP-122 User resource name ({@code users/<uuidv4>}). */
  public static String canonicalUserName(PublicUserId publicUserId) {
    return "users/" + publicUserId.value();
  }

  /**
   * Returns the canonical relative HTTP {@code Location} URI ({@code
   * /api/v1/studioRequests/<uuidv7>}).
   */
  public URI locationUri() {
    return URI.create("/api/v1/" + name);
  }

  @Override
  public String toString() {
    return "StudioRequest[name="
        + name
        + ", state="
        + state
        + ", displayName="
        + displayName
        + ", alias="
        + alias
        + ", description="
        + description
        + ", requestNote="
        + requestNote
        + ", createTime="
        + createTime
        + ", approveTime="
        + approveTime
        + ", rejectTime="
        + rejectTime
        + ", cancelTime="
        + cancelTime
        + ", sharedRejectionReason="
        + sharedRejectionReason
        + ", approvedStudio="
        + approvedStudio
        + ", approvedStudioAlias="
        + approvedStudioAlias
        + ", requester="
        + requester
        + ", requesterDisplayName="
        + requesterDisplayName
        + ", requesterEmail="
        + requesterEmail
        + ", privateRejectionReason="
        + (privateRejectionReason == null ? "null" : "[REDACTED]")
        + ", decidedBy="
        + decidedBy
        + ", decidedByEmail="
        + decidedByEmail
        + "]";
  }

  private static void validateCoreFields(
      String name, String displayName, @Nullable String description, @Nullable String requestNote) {
    checkArgument(
        StudioValidationSupport.isCanonicalStudioRequestName(name),
        "Studio request name must match canonical studioRequests/<uuidv7>: %s",
        name);
    StudioValidationSupport.requireDisplayName(displayName);
    if (description != null) {
      StudioValidationSupport.requireNormalizedMultilineField(
          "description", description, StudioValidationSupport.MAX_DESCRIPTION_LENGTH);
    }
    if (requestNote != null) {
      StudioValidationSupport.requireNormalizedMultilineField(
          "requestNote", requestNote, StudioValidationSupport.MAX_REQUEST_NOTE_LENGTH);
    }
  }

  private static void validateLifecycleState(
      StudioRequestState state,
      Instant createTime,
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String sharedRejectionReason,
      @Nullable String privateRejectionReason,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedStudioAlias) {
    var terminalTimestamp =
        switch (state) {
          case PENDING ->
              validatePendingState(
                  approveTime,
                  rejectTime,
                  cancelTime,
                  sharedRejectionReason,
                  privateRejectionReason,
                  approvedStudio,
                  approvedStudioAlias);
          case APPROVED ->
              validateApprovedState(
                  approveTime,
                  rejectTime,
                  cancelTime,
                  sharedRejectionReason,
                  privateRejectionReason,
                  approvedStudio,
                  approvedStudioAlias);
          case REJECTED ->
              validateRejectedState(
                  approveTime,
                  rejectTime,
                  cancelTime,
                  sharedRejectionReason,
                  privateRejectionReason,
                  approvedStudio,
                  approvedStudioAlias);
          case CANCELLED ->
              validateCancelledState(
                  approveTime,
                  rejectTime,
                  cancelTime,
                  sharedRejectionReason,
                  privateRejectionReason,
                  approvedStudio,
                  approvedStudioAlias);
        };
    terminalTimestamp.ifPresent(timestamp ->
        checkArgument(
            !timestamp.isBefore(createTime), "Terminal timestamp must not precede createTime"));
  }

  private static Optional<Instant> validatePendingState(
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String sharedRejectionReason,
      @Nullable String privateRejectionReason,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedStudioAlias) {
    checkArgument(
        approveTime == null && rejectTime == null && cancelTime == null,
        "PENDING Studio request must not populate terminal timestamps");
    requireNoApprovalFields(approvedStudio, approvedStudioAlias);
    requireNoRejectionReasons(sharedRejectionReason, privateRejectionReason);
    return Optional.empty();
  }

  private static Optional<Instant> validateApprovedState(
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String sharedRejectionReason,
      @Nullable String privateRejectionReason,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedStudioAlias) {
    checkArgument(
        rejectTime == null && cancelTime == null,
        "APPROVED Studio request must not populate rejectTime or cancelTime");
    requirePopulatedApprovalFields(approvedStudio, approvedStudioAlias);
    requireNoRejectionReasons(sharedRejectionReason, privateRejectionReason);
    return requireTerminalTimestamp("approveTime", approveTime);
  }

  private static Optional<Instant> validateRejectedState(
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String sharedRejectionReason,
      @Nullable String privateRejectionReason,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedStudioAlias) {
    checkArgument(
        approveTime == null && cancelTime == null,
        "REJECTED Studio request must not populate approveTime or cancelTime");
    requireNoApprovalFields(approvedStudio, approvedStudioAlias);
    validateRejectionReasonBounds(sharedRejectionReason, privateRejectionReason);
    return requireTerminalTimestamp("rejectTime", rejectTime);
  }

  private static Optional<Instant> validateCancelledState(
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String sharedRejectionReason,
      @Nullable String privateRejectionReason,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedStudioAlias) {
    checkArgument(
        approveTime == null && rejectTime == null,
        "CANCELLED Studio request must not populate approveTime or rejectTime");
    requireNoApprovalFields(approvedStudio, approvedStudioAlias);
    requireNoRejectionReasons(sharedRejectionReason, privateRejectionReason);
    return requireTerminalTimestamp("cancelTime", cancelTime);
  }

  private static Optional<Instant> requireTerminalTimestamp(
      String fieldName, @Nullable Instant timestamp) {
    checkArgument(timestamp != null, "%s must be present", fieldName);
    return Optional.of(timestamp);
  }

  private static void requirePopulatedApprovalFields(
      @Nullable String approvedStudio, @Nullable StudioAlias approvedStudioAlias) {
    checkArgument(
        approvedStudio != null
            && approvedStudioAlias != null
            && StudioValidationSupport.isCanonicalStudioName(approvedStudio),
        "APPROVED Studio request must populate canonical approvedStudio and approvedStudioAlias");
  }

  private static void requireNoApprovalFields(
      @Nullable String approvedStudio, @Nullable StudioAlias approvedStudioAlias) {
    checkArgument(
        approvedStudio == null && approvedStudioAlias == null,
        "Non-APPROVED Studio request must not populate approvedStudio or approvedStudioAlias");
  }

  private static void requireNoRejectionReasons(
      @Nullable String sharedRejectionReason, @Nullable String privateRejectionReason) {
    checkArgument(
        sharedRejectionReason == null && privateRejectionReason == null,
        "Non-REJECTED Studio request must not populate rejection reasons");
  }

  private static void validateRejectionReasonBounds(
      @Nullable String sharedRejectionReason, @Nullable String privateRejectionReason) {
    if (sharedRejectionReason != null) {
      StudioValidationSupport.requireNormalizedMultilineField(
          "sharedRejectionReason",
          sharedRejectionReason,
          StudioValidationSupport.MAX_SHARED_REJECTION_REASON_LENGTH);
    }
    if (privateRejectionReason != null) {
      StudioValidationSupport.requireNormalizedMultilineField(
          "privateRejectionReason",
          privateRejectionReason,
          StudioValidationSupport.MAX_PRIVATE_REJECTION_REASON_LENGTH);
    }
  }

  private static void validateAdminProjection(
      StudioRequestState state,
      @Nullable String requester,
      @Nullable String requesterDisplayName,
      @Nullable String requesterEmail,
      @Nullable String privateRejectionReason,
      @Nullable String decidedBy,
      @Nullable String decidedByEmail) {
    validateRequesterGroup(requester, requesterDisplayName, requesterEmail);
    validateDecidedByGroup(state, requester != null, decidedBy, decidedByEmail);
    checkArgument(
        privateRejectionReason == null || requester != null,
        "privateRejectionReason must never be populated on requester-scoped projections");
  }

  private static void validateRequesterGroup(
      @Nullable String requester,
      @Nullable String requesterDisplayName,
      @Nullable String requesterEmail) {
    if (requester == null) {
      checkArgument(
          requesterDisplayName == null && requesterEmail == null,
          "requester, requesterDisplayName, and requesterEmail must be populated together");
      return;
    }
    checkArgument(
        requesterDisplayName != null && requesterEmail != null,
        "requester, requesterDisplayName, and requesterEmail must be populated together");
    checkArgument(
        StudioValidationSupport.isCanonicalUserName(requester),
        "requester must match canonical users/<uuidv4>: %s",
        requester);
    StudioValidationSupport.requireTrimmedSingleLineField(
        "requesterDisplayName",
        requesterDisplayName,
        StudioValidationSupport.MAX_REQUESTER_DISPLAY_NAME_LENGTH);
    StudioValidationSupport.requireNormalizedEmail("requesterEmail", requesterEmail);
  }

  private static void validateDecidedByGroup(
      StudioRequestState state,
      boolean adminProjection,
      @Nullable String decidedBy,
      @Nullable String decidedByEmail) {
    if (decidedBy == null) {
      checkArgument(
          decidedByEmail == null, "decidedBy and decidedByEmail must be populated together");
      return;
    }
    checkArgument(
        decidedByEmail != null, "decidedBy and decidedByEmail must be populated together");
    checkArgument(
        adminProjection, "decidedBy must never be populated on requester-scoped projections");
    checkArgument(
        state == StudioRequestState.APPROVED || state == StudioRequestState.REJECTED,
        "decidedBy may only be populated on APPROVED or REJECTED Studio requests");
    checkArgument(
        StudioValidationSupport.isCanonicalUserName(decidedBy),
        "decidedBy must match canonical users/<uuidv4>: %s",
        decidedBy);
    StudioValidationSupport.requireNormalizedEmail("decidedByEmail", decidedByEmail);
  }
}
