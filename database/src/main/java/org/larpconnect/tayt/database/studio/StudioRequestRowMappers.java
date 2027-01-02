package org.larpconnect.tayt.database.studio;

import static java.util.Objects.requireNonNull;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;

/**
 * Shared {@link ResultSet} mappers projecting requester-scoped {@link StudioRequestRecord} and
 * admin-scoped {@link AdminStudioRequestRecord} instances from schema-qualified SQL rows.
 */
final class StudioRequestRowMappers {
  private StudioRequestRowMappers() {}

  static StudioRequestRecord mapRequesterRow(ResultSet rs, int rowNum) throws SQLException {
    var id =
        new StudioRequestId(
            requireNonNull(rs.getObject("id", UUID.class), "studio_requests.id must not be null"));
    var displayName =
        requireNonNull(
            rs.getString("display_name"), "studio_requests.display_name must not be null");
    var alias =
        StudioAlias.parse(
            requireNonNull(
                rs.getString("requested_alias"),
                "studio_requests.requested_alias must not be null"));
    var createTime =
        requireNonNull(
                rs.getObject("created_at", OffsetDateTime.class),
                "studio_requests.created_at must not be null")
            .toInstant();
    var approveTime = readOptionalInstant(rs, "approved_at");
    var rejectTime = readOptionalInstant(rs, "rejected_at");
    var cancelTime = readOptionalInstant(rs, "cancelled_at");
    var status =
        StudioRequestDatabaseSupport.computeStatus(
            rs.getBoolean("open_alias_present"),
            approveTime.isPresent(),
            rejectTime.isPresent(),
            cancelTime.isPresent());
    return new StudioRequestRecord(
        id,
        status,
        displayName,
        alias,
        Optional.ofNullable(rs.getString("description")),
        Optional.ofNullable(rs.getString("request_note")),
        createTime,
        approveTime,
        rejectTime,
        cancelTime,
        Optional.ofNullable(rs.getString("shared_reason")),
        Optional.ofNullable(rs.getObject("approved_studio_public_id", UUID.class))
            .map(PublicStudioId::new),
        Optional.ofNullable(rs.getString("approved_studio_alias")).map(StudioAlias::parse));
  }

  static AdminStudioRequestRecord mapAdminRow(ResultSet rs, int rowNum) throws SQLException {
    var coreRequest = mapRequesterRow(rs, rowNum);
    var requesterPublicId =
        new PublicUserId(
            requireNonNull(
                rs.getObject("requester_public_id", UUID.class),
                "requester_public_id must not be null"));
    var requesterDisplayName =
        requireNonNull(
            rs.getString("requester_display_name"), "requester_display_name must not be null");
    var requesterEmail =
        requireNonNull(rs.getString("requester_email"), "requester_email must not be null");
    var decidedByPublicId =
        Optional.ofNullable(rs.getObject("decided_by_public_id", UUID.class))
            .map(PublicUserId::new);
    var decidedByEmail = Optional.ofNullable(rs.getString("decided_by_email"));
    var privateReason = Optional.ofNullable(rs.getString("private_reason"));
    return new AdminStudioRequestRecord(
        coreRequest,
        requesterPublicId,
        requesterDisplayName,
        requesterEmail,
        decidedByPublicId,
        decidedByEmail,
        privateReason);
  }

  private static Optional<Instant> readOptionalInstant(ResultSet rs, String columnLabel)
      throws SQLException {
    return Optional.ofNullable(rs.getObject(columnLabel, OffsetDateTime.class))
        .map(OffsetDateTime::toInstant);
  }
}
